# Backend contract

The common backend contract models selectable implementations around the same
format-v1 files. It distinguishes provider discovery, capability reporting,
selection policy, and the opened backend itself.

## Provider and descriptor

An installed JVM bridge implements `GardeLogBackendProvider` and registers it
through `ServiceLoader`. A provider owns exactly one concrete
`GardeLogBackendMode`; `AUTO` is selection policy and is never a provider mode.
Its `GardeLogBackendDescriptor` reports backend information and a capability
set. Provider construction and descriptor access must not eagerly load an
optional native library or make ordinary JVM startup fail.

The capability registry has four values:

- `READ` — `readLast`, `readById`, and `readRange`;
- `APPEND` — `append` and write-side `flush` behavior;
- `VERIFY` — non-mutating `verify`;
- `REPAIR` — `rebuildIndex` and `repairPartialLastRecord`.

Every opened backend must implement every advertised capability without
falling back to another implementation. `close` is unconditional for every
opened backend. Availability is a separate gate: capabilities on an unavailable
descriptor document its intended profile but do not make it callable.
Experimental backends may expose only a subset, such as `READ` plus `VERIFY`.

Selection validates capabilities before provider `open` is called. Unless the
caller supplies an explicit non-empty requirement set, read-only
`LogStoreOptions` require exactly `READ` plus `VERIFY`; writable options require
`READ`, `APPEND`, `VERIFY`, and `REPAIR`. A capability mismatch is backend
unavailability, never permission to call an unsupported operation.

Export operations (`exportJsonl` and `exportTxt`) may be implemented above the
backend contract when `READ` is available.

## Selection and fallback

Providers open only themselves and never perform implicit fallback.
`GardeLogBackendSelector.select` owns fallback policy and returns an explicit
`GardeLogBackendSelection` containing:

- `requestedMode`;
- `selectedMode`, the concrete mode after resolving `AUTO` and before fallback;
- `resolvedMode`, the backend that was actually opened;
- `requiredCapabilities` used for the decision;
- the opened `backend`;
- `usedFallback` and a human-readable `fallbackReason`.

`GardeLogBackendSelector.open`, which returns only `GardeLogBackend`, defaults
`fallbackToJvm` to `false`. Fallback through that method therefore requires an
explicit opt-in. `select` is the preferred API when fallback is permitted,
because it preserves the full decision and reason; callers can still pass
`fallbackToJvm=false` to require the selected implementation.

Fallback eligibility is narrow. A missing/unavailable descriptor, missing
required capabilities, or `GardeLogBackendUnavailableException` from runtime
provider probing may fall back when policy permits. Providers must preserve the
original exception for I/O, corruption, file locking, permission, invalid
configuration, and all other operational failures; the selector must propagate
those failures and must not open a JVM store in response.

More than one provider for the same concrete mode is a configuration error and
must throw `GardeLogBackendProviderConflictException`, regardless of fallback
policy. Invalid configured modes and broken ServiceLoader providers likewise
propagate instead of being silently discarded. The compatibility selector
method is not suitable when the caller must audit an explicitly enabled
fallback.

## Format and mutation invariants

All backends target the normative format-v1 bytes. A valid GIDX describes
contiguous GLOG record ranges beginning immediately after the GLOG header. Gaps,
overlaps, non-increasing IDs, unsafe lengths/offset arithmetic, metadata that
does not match the referenced record, or a final indexed end inconsistent with
the data file are verification failures.

Repair operations must distinguish inspection from mutation. Verification is
read-only, and partial-tail truncation occurs only when explicitly requested.
Unknown record types, flags, and payload bytes remain opaque during reads and
index rebuilding.

## Compatibility fixtures

`test-vectors/manifest.tsv` is the canonical fixture inventory and declares
each real fixture's validity and expected issue code. JVM, C, C++, Rust, and
.NET tests must read that manifest, reject missing or unregistered fixture
directories, and agree with both `expected.json` and the observed issue. The JVM
generator must regenerate the registered tree outside the committed directory
and compare every generated file byte-for-byte before the gate passes.

## Integration boundaries and concurrency

The standalone C, C++, Rust, and .NET readers are not JVM backend providers
until a bridge module registers the SPI. Minecraft is a schema and adapter over
an opened JVM store, not a runtime backend provider.

Backend implementations must document their concurrency semantics. The current
Rust reader permits concurrent callers while protecting its shared seek cursor
with `Mutex<File>`; lookup, range, tail, and iterator reads are therefore safe
but cursor access is serialized rather than parallel positional I/O.
