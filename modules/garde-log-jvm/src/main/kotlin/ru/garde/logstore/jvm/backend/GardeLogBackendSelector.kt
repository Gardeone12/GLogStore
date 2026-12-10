package ru.garde.logstore.jvm.backend

import ru.garde.logstore.backend.GardeLogBackend
import ru.garde.logstore.backend.GardeLogBackendCapability
import ru.garde.logstore.backend.GardeLogBackendDescriptor
import ru.garde.logstore.backend.GardeLogBackendException
import ru.garde.logstore.backend.GardeLogBackendInfo
import ru.garde.logstore.backend.GardeLogBackendMode
import ru.garde.logstore.backend.GardeLogBackendProvider
import ru.garde.logstore.backend.GardeLogBackendProviderConflictException
import ru.garde.logstore.backend.GardeLogBackendSelection
import ru.garde.logstore.backend.GardeLogBackendStatus
import ru.garde.logstore.backend.GardeLogBackendUnavailableException
import ru.garde.logstore.core.LogStoreOptions
import ru.garde.logstore.jvm.JvmGardeLogBackendProvider
import ru.garde.logstore.nativebridge.CNativeBackend
import ru.garde.logstore.nativebridge.CSharpServiceBackend
import ru.garde.logstore.nativebridge.CppNativeBackend
import ru.garde.logstore.nativebridge.RustNativeBackend
import java.nio.file.Path
import java.util.ServiceLoader

/**
 * Selects an installed backend provider.
 *
 * Optional bridges register [GardeLogBackendProvider] through [ServiceLoader]. The compatibility
 * [open] method still returns only the opened backend; callers that permit fallback should prefer
 * [select] so the requested/resolved modes and reason remain visible.
 */
object GardeLogBackendSelector {
    @JvmStatic
    @JvmOverloads
    fun open(
        directory: Path,
        name: String = "history",
        options: LogStoreOptions = LogStoreOptions(),
        mode: GardeLogBackendMode = GardeLogBackendMode.AUTO,
        fallbackToJvm: Boolean = false,
        requiredCapabilities: Set<GardeLogBackendCapability> = requiredCapabilitiesFor(options),
    ): GardeLogBackend = select(directory, name, options, mode, fallbackToJvm, requiredCapabilities).backend

    @JvmStatic
    @JvmOverloads
    fun select(
        directory: Path,
        name: String = "history",
        options: LogStoreOptions = LogStoreOptions(),
        mode: GardeLogBackendMode = GardeLogBackendMode.AUTO,
        fallbackToJvm: Boolean = true,
        requiredCapabilities: Set<GardeLogBackendCapability> = requiredCapabilitiesFor(options),
    ): GardeLogBackendSelection {
        require(requiredCapabilities.isNotEmpty()) { "At least one backend capability must be required." }
        val required = requiredCapabilities.toSet()
        val selectedMode = resolveAuto(mode)
        val providers = loadProviders()
        val provider = providerForMode(providers, selectedMode)
        val descriptor = provider?.descriptor ?: unavailableDescriptor(selectedMode)
        val unavailable =
            when {
                !descriptor.info.available || provider == null -> descriptor
                !descriptor.capabilities.containsAll(required) -> capabilityMismatchDescriptor(descriptor, required)
                else -> null
            }
        if (unavailable != null) {
            return fallbackOrThrow(
                requestedMode = mode,
                selectedMode = selectedMode,
                requested = unavailable,
                directory = directory,
                name = name,
                options = options,
                fallbackToJvm = fallbackToJvm,
                requiredCapabilities = required,
                providers = providers,
            )
        }
        val availableProvider = checkNotNull(provider)

        return try {
            GardeLogBackendSelection(
                backend = availableProvider.open(directory, name, options),
                requestedMode = mode,
                resolvedMode = selectedMode,
                selectedMode = selectedMode,
                requiredCapabilities = required,
            )
        } catch (exception: GardeLogBackendUnavailableException) {
            if (selectedMode == GardeLogBackendMode.JVM || !fallbackToJvm) throw exception
            openJvmFallback(
                requestedMode = mode,
                selectedMode = selectedMode,
                directory = directory,
                name = name,
                options = options,
                reason = "Backend ${descriptor.info.id} failed to open: ${exception.message ?: exception::class.java.simpleName}",
                requiredCapabilities = required,
                providers = providers,
            )
        }
    }

    @JvmStatic
    fun availableBackends(): List<GardeLogBackendInfo> = backendDescriptors().map { it.info }

    @JvmStatic
    fun backendDescriptors(): List<GardeLogBackendDescriptor> {
        val providers = loadProviders()
        return GardeLogBackendMode.entries
            .filterNot { it == GardeLogBackendMode.AUTO }
            .map { mode ->
                providerForMode(providers, mode)?.descriptor ?: unavailableDescriptor(mode)
            }
    }

    private fun fallbackOrThrow(
        requestedMode: GardeLogBackendMode,
        selectedMode: GardeLogBackendMode,
        requested: GardeLogBackendDescriptor,
        directory: Path,
        name: String,
        options: LogStoreOptions,
        fallbackToJvm: Boolean,
        requiredCapabilities: Set<GardeLogBackendCapability>,
        providers: List<GardeLogBackendProvider>,
    ): GardeLogBackendSelection {
        if (!fallbackToJvm || selectedMode == GardeLogBackendMode.JVM) {
            throw GardeLogBackendException.unavailable(requested.info)
        }
        return openJvmFallback(
            requestedMode = requestedMode,
            selectedMode = selectedMode,
            directory = directory,
            name = name,
            options = options,
            reason = requested.info.reasonUnavailable ?: "Backend ${requested.info.id} is unavailable.",
            requiredCapabilities = requiredCapabilities,
            providers = providers,
        )
    }

    private fun openJvmFallback(
        requestedMode: GardeLogBackendMode,
        selectedMode: GardeLogBackendMode,
        directory: Path,
        name: String,
        options: LogStoreOptions,
        reason: String,
        requiredCapabilities: Set<GardeLogBackendCapability>,
        providers: List<GardeLogBackendProvider>,
    ): GardeLogBackendSelection {
        val provider =
            providerForMode(providers, GardeLogBackendMode.JVM)
                ?: throw GardeLogBackendUnavailableException("The JVM fallback provider is not installed.")
        if (!provider.descriptor.info.available) throw GardeLogBackendException.unavailable(provider.descriptor.info)
        if (!provider.descriptor.capabilities.containsAll(requiredCapabilities)) {
            throw GardeLogBackendException.unavailable(
                capabilityMismatchDescriptor(provider.descriptor, requiredCapabilities).info,
            )
        }
        return GardeLogBackendSelection(
            backend = provider.open(directory, name, options),
            requestedMode = requestedMode,
            resolvedMode = GardeLogBackendMode.JVM,
            fallbackReason = reason,
            selectedMode = selectedMode,
            requiredCapabilities = requiredCapabilities,
        )
    }

    private fun loadProviders(): List<GardeLogBackendProvider> {
        val builtIn = JvmGardeLogBackendProvider()
        val service = GardeLogBackendProvider::class.java
        val discovered =
            listOfNotNull(service.classLoader, Thread.currentThread().contextClassLoader)
                .distinct()
                .flatMap { ServiceLoader.load(service, it).stream().toList() }
                .distinctBy { it.type().name }
                .map { it.get() }
        val registered =
            (listOf(builtIn) + discovered)
                .distinctBy { provider -> provider::class.java.name }
                .sortedBy { provider -> provider::class.java.name }
                .onEach { provider ->
                    require(provider.descriptor.mode != GardeLogBackendMode.AUTO) {
                        "Backend provider ${provider::class.java.name} registered the AUTO policy as a concrete mode."
                    }
                }
        GardeLogBackendMode.entries.filterNot { it == GardeLogBackendMode.AUTO }.forEach { mode ->
            val candidates = registered.filter { it.descriptor.mode == mode }
            if (candidates.size > 1) throwProviderConflict(mode, candidates)
        }
        return registered
    }

    private fun resolveAuto(mode: GardeLogBackendMode): GardeLogBackendMode {
        if (mode != GardeLogBackendMode.AUTO) return mode
        val configured = System.getProperty(BACKEND_PROPERTY)?.trim()?.takeIf(String::isNotEmpty) ?: return GardeLogBackendMode.JVM
        val parsed =
            GardeLogBackendMode.entries.firstOrNull { it.name.equals(configured, ignoreCase = true) }
                ?: throw IllegalArgumentException(
                    "Unknown $BACKEND_PROPERTY value '$configured'. Expected one of " +
                        GardeLogBackendMode.entries.filterNot { it == GardeLogBackendMode.AUTO }.joinToString { it.name },
                )
        require(parsed != GardeLogBackendMode.AUTO) { "$BACKEND_PROPERTY must select a concrete backend mode." }
        return parsed
    }

    private fun providerForMode(
        providers: List<GardeLogBackendProvider>,
        mode: GardeLogBackendMode,
    ): GardeLogBackendProvider? {
        val candidates = providers.filter { it.descriptor.mode == mode }
        if (candidates.size > 1) throwProviderConflict(mode, candidates)
        return candidates.singleOrNull()
    }

    private fun throwProviderConflict(
        mode: GardeLogBackendMode,
        candidates: List<GardeLogBackendProvider>,
    ): Nothing =
        throw GardeLogBackendProviderConflictException(
            mode,
            candidates.map { it::class.java.name }.sorted(),
        )

    private fun capabilityMismatchDescriptor(
        descriptor: GardeLogBackendDescriptor,
        required: Set<GardeLogBackendCapability>,
    ): GardeLogBackendDescriptor {
        val missing = required - descriptor.capabilities
        return descriptor.copy(
            info =
                descriptor.info.copy(
                    available = false,
                    reasonUnavailable =
                        "Backend ${descriptor.info.id} lacks required capabilities: " +
                            missing.sortedBy { it.name }.joinToString { it.name },
                    status = GardeLogBackendStatus.UNAVAILABLE,
                ),
        )
    }

    private fun unavailableDescriptor(
        mode: GardeLogBackendMode,
        overrideReason: String? = null,
    ): GardeLogBackendDescriptor {
        val (info, capabilities) =
            when (mode) {
                GardeLogBackendMode.JVM ->
                    unavailableInfo("jvm", "JVM backend", "Kotlin/JVM", "JVM", "The JVM provider is not installed.") to
                        ALL_CAPABILITIES

                GardeLogBackendMode.MINECRAFT_JVM ->
                    unavailableInfo(
                        "minecraft-jvm",
                        "Minecraft JVM adapter",
                        "Kotlin/JVM",
                        "Minecraft JVM",
                        "Minecraft is a schema/adapter module; open the JVM backend and use garde-log-minecraft.",
                    ) to emptySet()

                GardeLogBackendMode.ANDROID ->
                    unavailableInfo(
                        "android",
                        "Android backend",
                        "Kotlin",
                        "Android",
                        "Android-specific storage integration is not implemented yet.",
                    ) to emptySet()

                GardeLogBackendMode.C_NATIVE -> CNativeBackend().info to READ_ONLY_CAPABILITIES
                GardeLogBackendMode.CPP_NATIVE -> CppNativeBackend().info to READ_ONLY_CAPABILITIES
                GardeLogBackendMode.RUST_NATIVE -> RustNativeBackend().info to READ_ONLY_CAPABILITIES
                GardeLogBackendMode.CSHARP_SERVICE -> CSharpServiceBackend().info to READ_ONLY_CAPABILITIES
                GardeLogBackendMode.AUTO -> error("AUTO does not describe a concrete backend.")
            }
        return GardeLogBackendDescriptor(
            mode = mode,
            info =
                if (overrideReason == null) {
                    info
                } else {
                    info.copy(available = false, reasonUnavailable = overrideReason)
                },
            capabilities = capabilities,
        )
    }

    private fun unavailableInfo(
        id: String,
        displayName: String,
        language: String,
        platform: String,
        reason: String,
    ): GardeLogBackendInfo =
        GardeLogBackendInfo(
            id = id,
            displayName = displayName,
            language = language,
            platform = platform,
            experimental = true,
            available = false,
            reasonUnavailable = reason,
        )

    private const val BACKEND_PROPERTY = "gardelogstore.backend"
    private val READ_ONLY_CAPABILITIES =
        setOf(GardeLogBackendCapability.READ, GardeLogBackendCapability.VERIFY)
    private val ALL_CAPABILITIES = GardeLogBackendCapability.entries.toSet()

    private fun requiredCapabilitiesFor(options: LogStoreOptions): Set<GardeLogBackendCapability> =
        if (options.readOnly) READ_ONLY_CAPABILITIES else ALL_CAPABILITIES
}
