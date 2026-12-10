package ru.garde.logstore.backend

import org.junit.jupiter.api.io.TempDir
import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.core.LogStoreOptions
import ru.garde.logstore.jvm.backend.GardeLogBackendSelector
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.util.ServiceConfigurationError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class GardeLogBackendSelectorTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun providersAreVisibleWithAnIsolatedContextClassLoader() {
        val thread = Thread.currentThread()
        val previous = thread.contextClassLoader
        try {
            thread.contextClassLoader = ClassLoader.getPlatformClassLoader()
            GardeLogStore.open(tempDir).use { assertTrue(it.verify().isValid) }
            GardeLogBackendSelector.open(tempDir).use { assertTrue(it.verify().ok) }
            assertTrue(GardeLogBackendSelector.backendDescriptors().any { it.info.id == "test-rust-bridge" })
        } finally {
            thread.contextClassLoader = previous
        }
    }

    @Test
    fun autoUsesJvmBackend() {
        GardeLogBackendSelector.select(tempDir).use { selection ->
            assertEquals(GardeLogBackendMode.AUTO, selection.requestedMode)
            assertEquals(GardeLogBackendMode.JVM, selection.selectedMode)
            assertEquals(GardeLogBackendMode.JVM, selection.resolvedMode)
            assertFalse(selection.usedFallback)
            selection.backend.append(BackendAppendRecord(type = 1, payload = byteArrayOf(1)))
            assertEquals(1, selection.backend.readLast(10).size)
            assertTrue(selection.backend.verify().ok)
        }
    }

    @Test
    fun unavailableBackendFallbackIsExplicitInSelection() {
        GardeLogBackendSelector.select(tempDir, mode = GardeLogBackendMode.C_NATIVE).use { selection ->
            assertEquals(GardeLogBackendMode.C_NATIVE, selection.requestedMode)
            assertEquals(GardeLogBackendMode.C_NATIVE, selection.selectedMode)
            assertEquals(GardeLogBackendMode.JVM, selection.resolvedMode)
            assertTrue(selection.usedFallback)
            assertNotNull(selection.fallbackReason)
            assertEquals("jvm", selection.backend.info.id)
        }
    }

    @Test
    fun unavailableBackendCanRejectFallback() {
        assertFailsWith<GardeLogBackendUnavailableException> {
            GardeLogBackendSelector.open(
                tempDir,
                mode = GardeLogBackendMode.C_NATIVE,
                fallbackToJvm = false,
            )
        }
    }

    @Test
    fun compatibilityOpenDoesNotHideFallbackByDefault() {
        assertFailsWith<GardeLogBackendUnavailableException> {
            GardeLogBackendSelector.open(tempDir, mode = GardeLogBackendMode.C_NATIVE)
        }
        assertFalse(Files.exists(tempDir.resolve("history.glog")))
        assertFalse(Files.exists(tempDir.resolve("history.gidx")))
    }

    @Test
    fun serviceLoadedProviderCanBeSelectedWithoutFallback() {
        GardeLogBackendSelector.select(
            tempDir,
            options = LogStoreOptions(readOnly = true),
            mode = GardeLogBackendMode.RUST_NATIVE,
            fallbackToJvm = false,
        ).use { selection ->
            assertEquals(GardeLogBackendMode.RUST_NATIVE, selection.selectedMode)
            assertEquals(GardeLogBackendMode.RUST_NATIVE, selection.resolvedMode)
            assertFalse(selection.usedFallback)
            assertEquals("test-rust-bridge", selection.backend.info.id)
            assertEquals(
                setOf(GardeLogBackendCapability.READ, GardeLogBackendCapability.VERIFY),
                selection.requiredCapabilities,
            )
        }
    }

    @Test
    fun writableSelectionRejectsReadOnlyProvider() {
        val exception =
            assertFailsWith<GardeLogBackendUnavailableException> {
                GardeLogBackendSelector.select(
                    tempDir,
                    mode = GardeLogBackendMode.RUST_NATIVE,
                    fallbackToJvm = false,
                )
            }

        assertTrue(exception.message.orEmpty().contains("APPEND"))
        assertFalse(Files.exists(tempDir.resolve("history.glog")))
    }

    @Test
    fun providerIoFailureNeverFallsBackOrMutatesFiles() {
        withSystemProperty(TestRustBackendProvider.FAILURE_PROPERTY, "io") {
            assertFailsWith<NoSuchFileException> {
                GardeLogBackendSelector.select(
                    tempDir,
                    mode = GardeLogBackendMode.RUST_NATIVE,
                    fallbackToJvm = true,
                    requiredCapabilities =
                        setOf(GardeLogBackendCapability.READ, GardeLogBackendCapability.VERIFY),
                )
            }
        }

        assertFalse(Files.exists(tempDir.resolve("history.glog")))
        assertFalse(Files.exists(tempDir.resolve("history.gidx")))
    }

    @Test
    fun typedUnavailableFailureCanFallbackAndPreservesSelectedMode() {
        GardeLogBackendSelector.select(tempDir).use { selection ->
            selection.backend.append(BackendAppendRecord(type = 1, payload = byteArrayOf(1)))
        }

        withSystemProperty(TestRustBackendProvider.FAILURE_PROPERTY, "unavailable") {
            GardeLogBackendSelector.select(
                tempDir,
                options = LogStoreOptions(readOnly = true),
                mode = GardeLogBackendMode.RUST_NATIVE,
                fallbackToJvm = true,
            ).use { selection ->
                assertEquals(GardeLogBackendMode.RUST_NATIVE, selection.selectedMode)
                assertEquals(GardeLogBackendMode.JVM, selection.resolvedMode)
                assertTrue(selection.usedFallback)
                assertTrue(selection.fallbackReason.orEmpty().contains("unavailable"))
            }
        }
    }

    @Test
    fun duplicateModeProvidersAreAlwaysAConfigurationError() {
        withAdditionalProvider(DuplicateRustBackendProvider::class.java) {
            val exception =
                assertFailsWith<GardeLogBackendProviderConflictException> {
                    GardeLogBackendSelector.select(tempDir)
                }
            assertEquals(GardeLogBackendMode.RUST_NATIVE, exception.mode)
            assertEquals(exception.providerClasses.sorted(), exception.providerClasses)
        }
        assertFalse(Files.exists(tempDir.resolve("history.glog")))
    }

    @Test
    fun brokenServiceProviderIsNotSilentlyDiscarded() {
        withAdditionalProvider(ThrowingBackendProvider::class.java) {
            assertFailsWith<ServiceConfigurationError> {
                GardeLogBackendSelector.backendDescriptors()
            }
        }
    }

    @Test
    fun registryDescribesEveryConcreteModeExactlyOnce() {
        val descriptors = GardeLogBackendSelector.backendDescriptors()

        assertEquals(GardeLogBackendMode.entries.filterNot { it == GardeLogBackendMode.AUTO }, descriptors.map { it.mode })
        assertEquals(descriptors.size, descriptors.map { it.mode }.distinct().size)
        assertTrue(descriptors.single { it.mode == GardeLogBackendMode.JVM }.capabilities.contains(GardeLogBackendCapability.APPEND))
        assertEquals(
            setOf(GardeLogBackendCapability.READ, GardeLogBackendCapability.VERIFY),
            descriptors.single { it.mode == GardeLogBackendMode.RUST_NATIVE }.capabilities,
        )
        assertFalse(descriptors.single { it.mode == GardeLogBackendMode.MINECRAFT_JVM }.info.available)
    }

    @Test
    fun invalidConfiguredBackendIsRejectedInsteadOfSilentlyUsingJvm() {
        val property = "gardelogstore.backend"
        val previous = System.getProperty(property)
        try {
            System.setProperty(property, "not-a-backend")
            assertFailsWith<IllegalArgumentException> {
                GardeLogBackendSelector.open(tempDir, mode = GardeLogBackendMode.AUTO)
            }
        } finally {
            if (previous == null) System.clearProperty(property) else System.setProperty(property, previous)
        }
    }

    @Test
    fun autoSelectionExposesTheConfiguredConcreteMode() {
        withSystemProperty("gardelogstore.backend", "RUST_NATIVE") {
            GardeLogBackendSelector.select(
                tempDir,
                options = LogStoreOptions(readOnly = true),
                mode = GardeLogBackendMode.AUTO,
                fallbackToJvm = false,
            ).use { selection ->
                assertEquals(GardeLogBackendMode.AUTO, selection.requestedMode)
                assertEquals(GardeLogBackendMode.RUST_NATIVE, selection.selectedMode)
                assertEquals(GardeLogBackendMode.RUST_NATIVE, selection.resolvedMode)
            }
        }
    }

    private fun <T> withSystemProperty(
        name: String,
        value: String,
        block: () -> T,
    ): T {
        val previous = System.getProperty(name)
        System.setProperty(name, value)
        return try {
            block()
        } finally {
            if (previous == null) System.clearProperty(name) else System.setProperty(name, previous)
        }
    }

    private fun <T> withAdditionalProvider(
        providerClass: Class<out GardeLogBackendProvider>,
        block: () -> T,
    ): T {
        val loaderRoot = Files.createTempDirectory(tempDir, "provider-loader-")
        val serviceFile =
            loaderRoot.resolve("META-INF/services/${GardeLogBackendProvider::class.java.name}")
        Files.createDirectories(serviceFile.parent)
        Files.writeString(serviceFile, providerClass.name + "\n")

        val thread = Thread.currentThread()
        val previous = thread.contextClassLoader
        URLClassLoader(arrayOf(loaderRoot.toUri().toURL()), previous).use { loader ->
            thread.contextClassLoader = loader
            return try {
                block()
            } finally {
                thread.contextClassLoader = previous
            }
        }
    }
}
