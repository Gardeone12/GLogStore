# Security Notes

GardeLogStore is an append-only binary log store. It is not a security boundary.
Raw payload bytes are stored as provided by the caller.

## Base64

Base64 in JSON Lines export is only a text representation of bytes. It does not
hide or protect payload contents.

## Experimental AES-GCM Helper

`AesGcmPayloadCipher` is an experimental JDK-based AES-GCM helper. It is useful
for testing an API shape and for caller-controlled experiments, but it is not
audited and should not be presented as production-secure by itself.

The helper:

- does not store keys
- does not create config files
- does not choose application policy
- does not enable encryption automatically in `GardeLogStore.append`

Callers are responsible for key generation, storage, rotation, access control,
and recovery policy outside this library.

## Recommended Posture For This Release

Use the payload cipher only as an opt-in experimental building block. Keep raw
payload handling, compression, and encryption decisions explicit in application
code until the project has a reviewed security design.