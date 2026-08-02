namespace GardeLogStore.Core;

/// <summary>Represents a decoded format-v1 record.</summary>
public sealed class GardeLogRecord
{
    /// <summary>Gets the positive, monotonically increasing identifier.</summary>
    public long Id { get; init; }

    /// <summary>Gets the application-defined Unix timestamp in milliseconds.</summary>
    public long TimestampMillis { get; init; }

    /// <summary>Gets the application-defined record type.</summary>
    public int Type { get; init; }

    /// <summary>Gets the application-defined flags.</summary>
    public int Flags { get; init; }

    /// <summary>Gets a private copy of the payload bytes.</summary>
    public byte[] Payload { get; init; } = Array.Empty<byte>();
}
