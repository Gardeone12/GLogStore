package ru.glog.jvm.backend

import ru.glog.backend.GlogBackend
import ru.glog.backend.GlogBackendCapability
import ru.glog.backend.GlogBackendDescriptor
import ru.glog.backend.GlogBackendException
import ru.glog.backend.GlogBackendInfo
import ru.glog.backend.GlogBackendMode
import ru.glog.backend.GlogBackendProvider
import ru.glog.backend.GlogBackendProviderConflictException
import ru.glog.backend.GlogBackendSelection
import ru.glog.backend.GlogBackendStatus
import ru.glog.backend.GlogBackendUnavailableException
import ru.glog.core.LogStoreOptions
import ru.glog.jvm.JvmGlogBackendProvider
import ru.glog.nativebridge.CNativeBackend
import ru.glog.nativebridge.CSharpServiceBackend
import ru.glog.nativebridge.CppNativeBackend
import ru.glog.nativebridge.RustNativeBackend
import java.nio.file.Path
import java.util.ServiceLoader

/**
 * Selects an installed backend provider.
 *
 * Optional bridges register [GlogBackendProvider] through [ServiceLoader]. The compatibility
 * [open] method still returns only the opened backend; callers that permit fallback should prefer
 * [select] so the requested/resolved modes and reason remain visible.
 */
object GlogBackendSelector {
    @JvmStatic
    @JvmOverloads
    fun open(
        directory: Path,
        name: String = "history",
        options: LogStoreOptions = LogStoreOptions(),
        mode: GlogBackendMode = GlogBackendMode.AUTO,
        fallbackToJvm: Boolean = false,
        requiredCapabilities: Set<GlogBackendCapability> = requiredCapabilitiesFor(options),
    ): GlogBackend = select(directory, name, options, mode, fallbackToJvm, requiredCapabilities).backend

    @JvmStatic
    @JvmOverloads
    fun select(
        directory: Path,
        name: String = "history",
        options: LogStoreOptions = LogStoreOptions(),
        mode: GlogBackendMode = GlogBackendMode.AUTO,
        fallbackToJvm: Boolean = true,
        requiredCapabilities: Set<GlogBackendCapability> = requiredCapabilitiesFor(options),
    ): GlogBackendSelection {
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
            GlogBackendSelection(
                backend = availableProvider.open(directory, name, options),
                requestedMode = mode,
                resolvedMode = selectedMode,
                selectedMode = selectedMode,
                requiredCapabilities = required,
            )
        } catch (exception: GlogBackendUnavailableException) {
            if (selectedMode == GlogBackendMode.JVM || !fallbackToJvm) throw exception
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
    fun availableBackends(): List<GlogBackendInfo> = backendDescriptors().map { it.info }

    @JvmStatic
    fun backendDescriptors(): List<GlogBackendDescriptor> {
        val providers = loadProviders()
        return GlogBackendMode.entries
            .filterNot { it == GlogBackendMode.AUTO }
            .map { mode ->
                providerForMode(providers, mode)?.descriptor ?: unavailableDescriptor(mode)
            }
    }

    private fun fallbackOrThrow(
        requestedMode: GlogBackendMode,
        selectedMode: GlogBackendMode,
        requested: GlogBackendDescriptor,
        directory: Path,
        name: String,
        options: LogStoreOptions,
        fallbackToJvm: Boolean,
        requiredCapabilities: Set<GlogBackendCapability>,
        providers: List<GlogBackendProvider>,
    ): GlogBackendSelection {
        if (!fallbackToJvm || selectedMode == GlogBackendMode.JVM) {
            throw GlogBackendException.unavailable(requested.info)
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
        requestedMode: GlogBackendMode,
        selectedMode: GlogBackendMode,
        directory: Path,
        name: String,
        options: LogStoreOptions,
        reason: String,
        requiredCapabilities: Set<GlogBackendCapability>,
        providers: List<GlogBackendProvider>,
    ): GlogBackendSelection {
        val provider =
            providerForMode(providers, GlogBackendMode.JVM)
                ?: throw GlogBackendUnavailableException("The JVM fallback provider is not installed.")
        if (!provider.descriptor.info.available) throw GlogBackendException.unavailable(provider.descriptor.info)
        if (!provider.descriptor.capabilities.containsAll(requiredCapabilities)) {
            throw GlogBackendException.unavailable(
                capabilityMismatchDescriptor(provider.descriptor, requiredCapabilities).info,
            )
        }
        return GlogBackendSelection(
            backend = provider.open(directory, name, options),
            requestedMode = requestedMode,
            resolvedMode = GlogBackendMode.JVM,
            fallbackReason = reason,
            selectedMode = selectedMode,
            requiredCapabilities = requiredCapabilities,
        )
    }

    private fun loadProviders(): List<GlogBackendProvider> {
        val builtIn = JvmGlogBackendProvider()
        val service = GlogBackendProvider::class.java
        val discovered =
            listOfNotNull(service.classLoader, Thread.currentThread().contextClassLoader)
                .distinct()
                .flatMap { ServiceLoader.load(service, it) }
        val registered =
            (listOf(builtIn) + discovered)
                .distinctBy { provider -> provider::class.java.name }
                .sortedBy { provider -> provider::class.java.name }
                .onEach { provider ->
                    require(provider.descriptor.mode != GlogBackendMode.AUTO) {
                        "Backend provider ${provider::class.java.name} registered the AUTO policy as a concrete mode."
                    }
                }
        GlogBackendMode.entries.filterNot { it == GlogBackendMode.AUTO }.forEach { mode ->
            val candidates = registered.filter { it.descriptor.mode == mode }
            if (candidates.size > 1) throwProviderConflict(mode, candidates)
        }
        return registered
    }

    private fun resolveAuto(mode: GlogBackendMode): GlogBackendMode {
        if (mode != GlogBackendMode.AUTO) return mode
        val configured = System.getProperty(BACKEND_PROPERTY)?.trim()?.takeIf(String::isNotEmpty) ?: return GlogBackendMode.JVM
        val parsed =
            GlogBackendMode.entries.firstOrNull { it.name.equals(configured, ignoreCase = true) }
                ?: throw IllegalArgumentException(
                    "Unknown $BACKEND_PROPERTY value '$configured'. Expected one of " +
                        GlogBackendMode.entries.filterNot { it == GlogBackendMode.AUTO }.joinToString { it.name },
                )
        require(parsed != GlogBackendMode.AUTO) { "$BACKEND_PROPERTY must select a concrete backend mode." }
        return parsed
    }

    private fun providerForMode(
        providers: List<GlogBackendProvider>,
        mode: GlogBackendMode,
    ): GlogBackendProvider? {
        val candidates = providers.filter { it.descriptor.mode == mode }
        if (candidates.size > 1) throwProviderConflict(mode, candidates)
        return candidates.singleOrNull()
    }

    private fun throwProviderConflict(
        mode: GlogBackendMode,
        candidates: List<GlogBackendProvider>,
    ): Nothing =
        throw GlogBackendProviderConflictException(
            mode,
            candidates.map { it::class.java.name }.sorted(),
        )

    private fun capabilityMismatchDescriptor(
        descriptor: GlogBackendDescriptor,
        required: Set<GlogBackendCapability>,
    ): GlogBackendDescriptor {
        val missing = required - descriptor.capabilities
        return descriptor.copy(
            info =
                descriptor.info.copy(
                    available = false,
                    reasonUnavailable =
                        "Backend ${descriptor.info.id} lacks required capabilities: " +
                            missing.sortedBy { it.name }.joinToString { it.name },
                    status = GlogBackendStatus.UNAVAILABLE,
                ),
        )
    }

    private fun unavailableDescriptor(
        mode: GlogBackendMode,
        overrideReason: String? = null,
    ): GlogBackendDescriptor {
        val (info, capabilities) =
            when (mode) {
                GlogBackendMode.JVM ->
                    unavailableInfo("jvm", "JVM backend", "Kotlin/JVM", "JVM", "The JVM provider is not installed.") to
                        ALL_CAPABILITIES

                GlogBackendMode.MINECRAFT_JVM ->
                    unavailableInfo(
                        "minecraft-jvm",
                        "Minecraft JVM adapter",
                        "Kotlin/JVM",
                        "Minecraft JVM",
                        "Minecraft is a schema/adapter module; open the JVM backend and use glog-minecraft.",
                    ) to emptySet()

                GlogBackendMode.ANDROID ->
                    unavailableInfo(
                        "android",
                        "Android backend",
                        "Kotlin",
                        "Android",
                        "Android-specific storage integration is not implemented yet.",
                    ) to emptySet()

                GlogBackendMode.C_NATIVE -> CNativeBackend().info to READ_ONLY_CAPABILITIES
                GlogBackendMode.CPP_NATIVE -> CppNativeBackend().info to READ_ONLY_CAPABILITIES
                GlogBackendMode.RUST_NATIVE -> RustNativeBackend().info to READ_ONLY_CAPABILITIES
                GlogBackendMode.CSHARP_SERVICE -> CSharpServiceBackend().info to READ_ONLY_CAPABILITIES
                GlogBackendMode.AUTO -> error("AUTO does not describe a concrete backend.")
            }
        return GlogBackendDescriptor(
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
    ): GlogBackendInfo =
        GlogBackendInfo(
            id = id,
            displayName = displayName,
            language = language,
            platform = platform,
            experimental = true,
            available = false,
            reasonUnavailable = reason,
        )

    private const val BACKEND_PROPERTY = "glog.backend"
    private val READ_ONLY_CAPABILITIES =
        setOf(GlogBackendCapability.READ, GlogBackendCapability.VERIFY)
    private val ALL_CAPABILITIES = GlogBackendCapability.entries.toSet()

    private fun requiredCapabilitiesFor(options: LogStoreOptions): Set<GlogBackendCapability> =
        if (options.readOnly) READ_ONLY_CAPABILITIES else ALL_CAPABILITIES
}
