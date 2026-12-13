package ru.glog.backend

import org.junit.jupiter.api.io.TempDir
import ru.glog.Glog
import ru.glog.core.LogStoreOptions
import ru.glog.jvm.backend.GlogBackendSelector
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

class GlogBackendSelectorTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun providersAreVisibleWithAnIsolatedContextClassLoader() {
        val thread = Thread.currentThread()
        val previous = thread.contextClassLoader
        try {
            thread.contextClassLoader = ClassLoader.getPlatformClassLoader()
            Glog.open(tempDir).use { assertTrue(it.verify().isValid) }
            GlogBackendSelector.open(tempDir).use { assertTrue(it.verify().ok) }
            assertTrue(GlogBackendSelector.backendDescriptors().any { it.info.id == "test-rust-bridge" })
        } finally {
            thread.contextClassLoader = previous
        }
    }

    @Test
    fun autoUsesJvmBackend() {
        GlogBackendSelector.select(tempDir).use { selection ->
            assertEquals(GlogBackendMode.AUTO, selection.requestedMode)
            assertEquals(GlogBackendMode.JVM, selection.selectedMode)
            assertEquals(GlogBackendMode.JVM, selection.resolvedMode)
            assertFalse(selection.usedFallback)
            selection.backend.append(BackendAppendRecord(type = 1, payload = byteArrayOf(1)))
            assertEquals(1, selection.backend.readLast(10).size)
            assertTrue(selection.backend.verify().ok)
        }
    }

    @Test
    fun unavailableBackendFallbackIsExplicitInSelection() {
        GlogBackendSelector.select(tempDir, mode = GlogBackendMode.C_NATIVE).use { selection ->
            assertEquals(GlogBackendMode.C_NATIVE, selection.requestedMode)
            assertEquals(GlogBackendMode.C_NATIVE, selection.selectedMode)
            assertEquals(GlogBackendMode.JVM, selection.resolvedMode)
            assertTrue(selection.usedFallback)
            assertNotNull(selection.fallbackReason)
            assertEquals("jvm", selection.backend.info.id)
        }
    }

    @Test
    fun unavailableBackendCanRejectFallback() {
        assertFailsWith<GlogBackendUnavailableException> {
            GlogBackendSelector.open(
                tempDir,
                mode = GlogBackendMode.C_NATIVE,
                fallbackToJvm = false,
            )
        }
    }

    @Test
    fun compatibilityOpenDoesNotHideFallbackByDefault() {
        assertFailsWith<GlogBackendUnavailableException> {
            GlogBackendSelector.open(tempDir, mode = GlogBackendMode.C_NATIVE)
        }
        assertFalse(Files.exists(tempDir.resolve("history.glog")))
        assertFalse(Files.exists(tempDir.resolve("history.gidx")))
    }

    @Test
    fun serviceLoadedProviderCanBeSelectedWithoutFallback() {
        GlogBackendSelector.select(
            tempDir,
            options = LogStoreOptions(readOnly = true),
            mode = GlogBackendMode.RUST_NATIVE,
            fallbackToJvm = false,
        ).use { selection ->
            assertEquals(GlogBackendMode.RUST_NATIVE, selection.selectedMode)
            assertEquals(GlogBackendMode.RUST_NATIVE, selection.resolvedMode)
            assertFalse(selection.usedFallback)
            assertEquals("test-rust-bridge", selection.backend.info.id)
            assertEquals(
                setOf(GlogBackendCapability.READ, GlogBackendCapability.VERIFY),
                selection.requiredCapabilities,
            )
        }
    }

    @Test
    fun writableSelectionRejectsReadOnlyProvider() {
        val exception =
            assertFailsWith<GlogBackendUnavailableException> {
                GlogBackendSelector.select(
                    tempDir,
                    mode = GlogBackendMode.RUST_NATIVE,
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
                GlogBackendSelector.select(
                    tempDir,
                    mode = GlogBackendMode.RUST_NATIVE,
                    fallbackToJvm = true,
                    requiredCapabilities =
                        setOf(GlogBackendCapability.READ, GlogBackendCapability.VERIFY),
                )
            }
        }

        assertFalse(Files.exists(tempDir.resolve("history.glog")))
        assertFalse(Files.exists(tempDir.resolve("history.gidx")))
    }

    @Test
    fun typedUnavailableFailureCanFallbackAndPreservesSelectedMode() {
        GlogBackendSelector.select(tempDir).use { selection ->
            selection.backend.append(BackendAppendRecord(type = 1, payload = byteArrayOf(1)))
        }

        withSystemProperty(TestRustBackendProvider.FAILURE_PROPERTY, "unavailable") {
            GlogBackendSelector.select(
                tempDir,
                options = LogStoreOptions(readOnly = true),
                mode = GlogBackendMode.RUST_NATIVE,
                fallbackToJvm = true,
            ).use { selection ->
                assertEquals(GlogBackendMode.RUST_NATIVE, selection.selectedMode)
                assertEquals(GlogBackendMode.JVM, selection.resolvedMode)
                assertTrue(selection.usedFallback)
                assertTrue(selection.fallbackReason.orEmpty().contains("unavailable"))
            }
        }
    }

    @Test
    fun duplicateModeProvidersAreAlwaysAConfigurationError() {
        withAdditionalProvider(DuplicateRustBackendProvider::class.java) {
            val exception =
                assertFailsWith<GlogBackendProviderConflictException> {
                    GlogBackendSelector.select(tempDir)
                }
            assertEquals(GlogBackendMode.RUST_NATIVE, exception.mode)
            assertEquals(exception.providerClasses.sorted(), exception.providerClasses)
        }
        assertFalse(Files.exists(tempDir.resolve("history.glog")))
    }

    @Test
    fun brokenServiceProviderIsNotSilentlyDiscarded() {
        withAdditionalProvider(ThrowingBackendProvider::class.java) {
            assertFailsWith<ServiceConfigurationError> {
                GlogBackendSelector.backendDescriptors()
            }
        }
    }

    @Test
    fun registryDescribesEveryConcreteModeExactlyOnce() {
        val descriptors = GlogBackendSelector.backendDescriptors()

        assertEquals(GlogBackendMode.entries.filterNot { it == GlogBackendMode.AUTO }, descriptors.map { it.mode })
        assertEquals(descriptors.size, descriptors.map { it.mode }.distinct().size)
        assertTrue(descriptors.single { it.mode == GlogBackendMode.JVM }.capabilities.contains(GlogBackendCapability.APPEND))
        assertEquals(
            setOf(GlogBackendCapability.READ, GlogBackendCapability.VERIFY),
            descriptors.single { it.mode == GlogBackendMode.RUST_NATIVE }.capabilities,
        )
        assertFalse(descriptors.single { it.mode == GlogBackendMode.MINECRAFT_JVM }.info.available)
    }

    @Test
    fun invalidConfiguredBackendIsRejectedInsteadOfSilentlyUsingJvm() {
        val property = "glog.backend"
        val previous = System.getProperty(property)
        try {
            System.setProperty(property, "not-a-backend")
            assertFailsWith<IllegalArgumentException> {
                GlogBackendSelector.open(tempDir, mode = GlogBackendMode.AUTO)
            }
        } finally {
            if (previous == null) System.clearProperty(property) else System.setProperty(property, previous)
        }
    }

    @Test
    fun autoSelectionExposesTheConfiguredConcreteMode() {
        withSystemProperty("glog.backend", "RUST_NATIVE") {
            GlogBackendSelector.select(
                tempDir,
                options = LogStoreOptions(readOnly = true),
                mode = GlogBackendMode.AUTO,
                fallbackToJvm = false,
            ).use { selection ->
                assertEquals(GlogBackendMode.AUTO, selection.requestedMode)
                assertEquals(GlogBackendMode.RUST_NATIVE, selection.selectedMode)
                assertEquals(GlogBackendMode.RUST_NATIVE, selection.resolvedMode)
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
        providerClass: Class<out GlogBackendProvider>,
        block: () -> T,
    ): T {
        val loaderRoot = Files.createTempDirectory(tempDir, "provider-loader-")
        val serviceFile =
            loaderRoot.resolve("META-INF/services/${GlogBackendProvider::class.java.name}")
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
