# Payload Envelope

The payload envelope is a small optional wrapper for bytes stored inside a
GardeLogStore record payload. It exists so future compression and encryption
layers can share a predictable payload-level container.

It does not change the outer `.glog` record format and does not change `.gidx`.
Existing raw payloads remain valid.

## Layout

All integer fields are big-endian.

- magic: 4 bytes, `GLP1`
- flags: 4-byte signed integer
- codec id length: 2-byte unsigned length
- original payload size: 4-byte signed integer
- transformed payload size: 4-byte signed integer
- codec id: UTF-8 bytes
- transformed payload bytes

`PayloadEnvelopeCodec.decode(bytes)` returns `null` when bytes do not start with
`GLP1`. If bytes do start with `GLP1` but the envelope is malformed, decoding
fails with an argument error.

## Compression

Compression is opt-in. `PayloadCompression.encodeCompressed(payload, codec)`
returns envelope bytes that can be passed to `GardeLogStore.append` as the
payload. `PayloadCompression.decodeCompressed(payload)` returns raw bytes when
the payload is not an envelope.

Built-in codecs:

- `NoCompressionCodec` with id `none`
- `GzipCompressionCodec` with id `gzip`

The store does not compress automatically.

## Encryption

The experimental cipher API is separate from the store and separate from any
automatic append behavior. Callers may combine encryption with an envelope in
application code, but this release does not define a production policy for that.
See [`SECURITY_NOTES.md`](SECURITY_NOTES.md).