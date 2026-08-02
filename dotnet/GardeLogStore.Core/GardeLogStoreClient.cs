using System.Buffers.Binary;

namespace GardeLogStore.Core;

/// <summary>Reads GardeLogStore format-v1 files without modifying them.</summary>
public sealed class GardeLogStoreClient
{
    private const int HeaderSize = 8;
    private const int IndexEntrySize = 36;
    private const int MinimumStoredRecordSize = 32;
    private const int MaximumPayloadSize = 256 * 1024 * 1024;

    private readonly record struct RecordMetadata(
        long Id,
        long TimestampMillis,
        int Type,
        int Flags,
        long Offset,
        int Length);

    /// <summary>Gets the normalized directory containing the store.</summary>
    public string DirectoryPath { get; }

    /// <summary>Gets the store name without an extension.</summary>
    public string Name { get; }

    /// <summary>Gets the normalized path to the data file.</summary>
    public string GlogPath { get; }

    /// <summary>Gets the normalized path to the index file.</summary>
    public string GidxPath { get; }

    /// <summary>Creates a read-only format-v1 client.</summary>
    /// <exception cref="ArgumentException">The name is unsafe or either argument is blank.</exception>
    public GardeLogStoreClient(string directoryPath, string name)
    {
        ArgumentException.ThrowIfNullOrWhiteSpace(directoryPath);
        ValidateName(name);

        DirectoryPath = Path.GetFullPath(directoryPath);
        Name = name;
        GlogPath = ResolveStorePath(DirectoryPath, name + ".glog");
        GidxPath = ResolveStorePath(DirectoryPath, name + ".gidx");
    }

    /// <summary>Verifies the data stream, CRC32 values, and index correspondence.</summary>
    public GardeLogVerifyResult Verify(CancellationToken cancellationToken = default)
    {
        try
        {
            var dataEntries = ScanData(cancellationToken);
            var indexEntries = ReadIndex(cancellationToken);
            if (dataEntries.Count != indexEntries.Count)
            {
                throw new GardeLogFormatException(
                    $"Index has {indexEntries.Count} entries, but data has {dataEntries.Count} records.",
                    GardeLogIssueKind.IndexOutOfSync);
            }

            for (var index = 0; index < dataEntries.Count; index++)
            {
                cancellationToken.ThrowIfCancellationRequested();
                if (dataEntries[index] != indexEntries[index])
                {
                    throw new GardeLogFormatException(
                        $"Index entry {index} does not match the data record.",
                        GardeLogIssueKind.IndexOutOfSync);
                }
            }

            return new GardeLogVerifyResult
            {
                Ok = true,
                IssueKind = GardeLogIssueKind.None,
                IssueCount = 0,
                RecordCount = dataEntries.Count,
                IndexEntryCount = indexEntries.Count,
                Message = "Data and index are valid format-v1 files.",
            };
        }
        catch (Exception exception) when (
            exception is IOException or UnauthorizedAccessException or GardeLogFormatException)
        {
            return exception is GardeLogFormatException formatException
                ? Invalid(formatException.Message, formatException.IssueKind)
                : Invalid(exception.Message, GardeLogIssueKind.InvalidMagic);
        }
    }

    /// <summary>Reads the last <paramref name="limit"/> records using the index.</summary>
    public IReadOnlyList<GardeLogRecord> ReadLast(
        int limit,
        CancellationToken cancellationToken = default)
    {
        ArgumentOutOfRangeException.ThrowIfNegative(limit);
        if (limit == 0)
        {
            return Array.Empty<GardeLogRecord>();
        }

        var metadata = ReadIndex(cancellationToken);
        var start = Math.Max(0, metadata.Count - limit);
        return ReadRecords(metadata, start, metadata.Count - start, cancellationToken);
    }

    /// <summary>Reads a record by its positive identifier, or returns <see langword="null"/>.</summary>
    public GardeLogRecord? ReadById(long id, CancellationToken cancellationToken = default)
    {
        ArgumentOutOfRangeException.ThrowIfNegativeOrZero(id);
        var metadata = ReadIndex(cancellationToken);
        var low = 0;
        var high = metadata.Count - 1;
        while (low <= high)
        {
            cancellationToken.ThrowIfCancellationRequested();
            var middle = low + ((high - low) / 2);
            var candidate = metadata[middle];
            if (candidate.Id == id)
            {
                using var stream = OpenRead(GlogPath);
                return ReadRecordAt(stream, candidate, cancellationToken);
            }

            if (candidate.Id < id)
            {
                low = middle + 1;
            }
            else
            {
                high = middle - 1;
            }
        }

        return null;
    }

    /// <summary>Reads records with identifiers greater than or equal to <paramref name="startId"/>.</summary>
    public IReadOnlyList<GardeLogRecord> ReadRange(
        long startId,
        int limit,
        CancellationToken cancellationToken = default)
    {
        ArgumentOutOfRangeException.ThrowIfNegativeOrZero(startId);
        ArgumentOutOfRangeException.ThrowIfNegative(limit);
        var metadata = ReadIndex(cancellationToken);
        var start = metadata.BinarySearch(
            new RecordMetadata(startId, 0, 0, 0, 0, 0),
            RecordMetadataIdComparer.Instance);
        if (start < 0)
        {
            start = ~start;
        }

        return ReadRecords(metadata, start, Math.Min(limit, metadata.Count - start), cancellationToken);
    }

    private static void ValidateName(string name)
    {
        ArgumentException.ThrowIfNullOrWhiteSpace(name);
        if (name is "." or ".." ||
            name.IndexOfAny(['/', '\\', ':']) >= 0 ||
            name.Any(character => char.IsControl(character) || Path.GetInvalidFileNameChars().Contains(character)))
        {
            throw new ArgumentException("Store name must be one safe file-name component.", nameof(name));
        }
    }

    private static string ResolveStorePath(string directory, string fileName)
    {
        var candidate = Path.GetFullPath(Path.Combine(directory, fileName));
        var prefix = directory.EndsWith(Path.DirectorySeparatorChar)
            ? directory
            : directory + Path.DirectorySeparatorChar;
        if (!candidate.StartsWith(prefix, StringComparison.OrdinalIgnoreCase))
        {
            throw new ArgumentException("Store path escapes the requested directory.", nameof(fileName));
        }

        return candidate;
    }

    private List<RecordMetadata> ScanData(CancellationToken cancellationToken)
    {
        using var stream = OpenRead(GlogPath);
        ValidateHeader(stream, "GLOG"u8);
        var result = new List<RecordMetadata>();
        var offset = (long)HeaderSize;
        long previousId = 0;
        while (offset < stream.Length)
        {
            cancellationToken.ThrowIfCancellationRequested();
            var metadata = ReadRecordMetadataAt(stream, offset, cancellationToken);
            if (metadata.Id <= previousId)
            {
                throw new GardeLogFormatException(
                    $"Record id {metadata.Id} is not strictly increasing.",
                    metadata.Id == previousId
                        ? GardeLogIssueKind.DuplicateId
                        : GardeLogIssueKind.NonMonotonicId);
            }

            result.Add(metadata);
            previousId = metadata.Id;
            offset = checked(offset + metadata.Length);
        }

        return result;
    }

    private List<RecordMetadata> ReadIndex(CancellationToken cancellationToken)
    {
        using var stream = OpenRead(GidxPath);
        ValidateHeader(stream, "GIDX"u8);
        var remaining = stream.Length - HeaderSize;
        if (remaining < 0 || remaining % IndexEntrySize != 0)
        {
            throw new GardeLogFormatException(
                "Index file has trailing or incomplete bytes.",
                GardeLogIssueKind.IndexCorrupt);
        }

        var count = checked((int)(remaining / IndexEntrySize));
        var result = new List<RecordMetadata>(count);
        var bytes = new byte[IndexEntrySize];
        long previousId = 0;
        long previousEnd = HeaderSize;
        for (var ordinal = 0; ordinal < count; ordinal++)
        {
            cancellationToken.ThrowIfCancellationRequested();
            stream.ReadExactly(bytes);
            var entry = new RecordMetadata(
                BinaryPrimitives.ReadInt64BigEndian(bytes.AsSpan(0, 8)),
                BinaryPrimitives.ReadInt64BigEndian(bytes.AsSpan(8, 8)),
                BinaryPrimitives.ReadInt32BigEndian(bytes.AsSpan(16, 4)),
                BinaryPrimitives.ReadInt32BigEndian(bytes.AsSpan(20, 4)),
                BinaryPrimitives.ReadInt64BigEndian(bytes.AsSpan(24, 8)),
                BinaryPrimitives.ReadInt32BigEndian(bytes.AsSpan(32, 4)));
            if (entry.Id <= previousId || entry.Offset < HeaderSize ||
                entry.Offset != previousEnd || entry.Length < MinimumStoredRecordSize + 4)
            {
                throw new GardeLogFormatException(
                    $"Invalid index entry {ordinal}.",
                    GardeLogIssueKind.IndexCorrupt);
            }

            result.Add(entry);
            previousId = entry.Id;
            previousEnd = checked(entry.Offset + entry.Length);
        }

        return result;
    }

    private IReadOnlyList<GardeLogRecord> ReadRecords(
        List<RecordMetadata> metadata,
        int start,
        int count,
        CancellationToken cancellationToken)
    {
        if (count == 0)
        {
            return Array.Empty<GardeLogRecord>();
        }

        using var stream = OpenRead(GlogPath);
        ValidateHeader(stream, "GLOG"u8);
        var result = new List<GardeLogRecord>(count);
        for (var index = start; index < start + count; index++)
        {
            cancellationToken.ThrowIfCancellationRequested();
            result.Add(ReadRecordAt(stream, metadata[index], cancellationToken));
        }

        return result;
    }

    private static FileStream OpenRead(string path) => new(
        path,
        FileMode.Open,
        FileAccess.Read,
        FileShare.ReadWrite | FileShare.Delete,
        64 * 1024,
        FileOptions.SequentialScan);

    private static void ValidateHeader(FileStream stream, ReadOnlySpan<byte> expectedMagic)
    {
        Span<byte> header = stackalloc byte[HeaderSize];
        try
        {
            stream.Position = 0;
            stream.ReadExactly(header);
        }
        catch (EndOfStreamException exception)
        {
            throw new GardeLogFormatException(
                "File header is truncated.",
                exception,
                GardeLogIssueKind.InvalidMagic);
        }

        if (!header[..4].SequenceEqual(expectedMagic))
        {
            throw new GardeLogFormatException("Invalid file magic.", GardeLogIssueKind.InvalidMagic);
        }

        var version = BinaryPrimitives.ReadInt32BigEndian(header[4..]);
        if (version != 1)
        {
            throw new GardeLogFormatException(
                $"Unsupported format version {version}.",
                GardeLogIssueKind.UnsupportedVersion);
        }
    }

    private static RecordMetadata ReadRecordMetadataAt(
        FileStream stream,
        long offset,
        CancellationToken cancellationToken)
    {
        var (_, metadata) = ReadRecordAndMetadataAt(stream, offset, cancellationToken, includePayload: false);
        return metadata;
    }

    private static GardeLogRecord ReadRecordAt(
        FileStream stream,
        RecordMetadata expected,
        CancellationToken cancellationToken)
    {
        var (record, actual) = ReadRecordAndMetadataAt(stream, expected.Offset, cancellationToken, includePayload: true);
        if (actual != expected)
        {
            throw new GardeLogFormatException("Index metadata does not match the data record.");
        }

        return record!;
    }

    private static (GardeLogRecord? Record, RecordMetadata Metadata) ReadRecordAndMetadataAt(
        FileStream stream,
        long offset,
        CancellationToken cancellationToken,
        bool includePayload)
    {
        cancellationToken.ThrowIfCancellationRequested();
        if (offset < HeaderSize || offset > stream.Length - sizeof(int))
        {
            throw new GardeLogFormatException(
                $"Incomplete record length at offset {offset}.",
                GardeLogIssueKind.PartialLastRecord);
        }

        stream.Position = offset;
        Span<byte> lengthBytes = stackalloc byte[sizeof(int)];
        stream.ReadExactly(lengthBytes);
        var storedLength = BinaryPrimitives.ReadInt32BigEndian(lengthBytes);
        if (storedLength < MinimumStoredRecordSize ||
            storedLength > MaximumPayloadSize + MinimumStoredRecordSize)
        {
            throw new GardeLogFormatException(
                $"Invalid stored record length {storedLength} at {offset}.",
                GardeLogIssueKind.InvalidLength);
        }

        var totalLength = checked(storedLength + sizeof(int));
        if (offset > stream.Length - totalLength)
        {
            throw new GardeLogFormatException(
                $"Truncated record at offset {offset}.",
                GardeLogIssueKind.PartialLastRecord);
        }

        var body = GC.AllocateUninitializedArray<byte>(storedLength);
        stream.ReadExactly(body);
        var id = BinaryPrimitives.ReadInt64BigEndian(body.AsSpan(0, 8));
        var timestamp = BinaryPrimitives.ReadInt64BigEndian(body.AsSpan(8, 8));
        var type = BinaryPrimitives.ReadInt32BigEndian(body.AsSpan(16, 4));
        var flags = BinaryPrimitives.ReadInt32BigEndian(body.AsSpan(20, 4));
        var payloadLength = BinaryPrimitives.ReadInt32BigEndian(body.AsSpan(24, 4));
        if (id <= 0)
        {
            throw new GardeLogFormatException(
                $"Invalid record id {id} at offset {offset}.",
                GardeLogIssueKind.InvalidId);
        }

        if (payloadLength < 0 || payloadLength > MaximumPayloadSize ||
            storedLength != checked(payloadLength + MinimumStoredRecordSize))
        {
            throw new GardeLogFormatException(
                $"Invalid record metadata at offset {offset}.",
                GardeLogIssueKind.InvalidLength);
        }

        var expectedCrc = BinaryPrimitives.ReadUInt32BigEndian(body.AsSpan(storedLength - sizeof(uint)));
        var actualCrc = ComputeCrc32(body.AsSpan(0, storedLength - sizeof(uint)));
        if (expectedCrc != actualCrc)
        {
            throw new GardeLogFormatException(
                $"CRC32 mismatch at offset {offset}.",
                GardeLogIssueKind.CrcMismatch);
        }

        var metadata = new RecordMetadata(id, timestamp, type, flags, offset, totalLength);
        var record = includePayload
            ? new GardeLogRecord
            {
                Id = id,
                TimestampMillis = timestamp,
                Type = type,
                Flags = flags,
                Payload = body.AsSpan(28, payloadLength).ToArray(),
            }
            : null;
        return (record, metadata);
    }

    private static uint ComputeCrc32(ReadOnlySpan<byte> bytes)
    {
        var crc = uint.MaxValue;
        foreach (var value in bytes)
        {
            crc ^= value;
            for (var bit = 0; bit < 8; bit++)
            {
                var mask = unchecked(0U - (crc & 1U));
                crc = (crc >> 1) ^ (0xedb88320U & mask);
            }
        }

        return ~crc;
    }

    private static GardeLogVerifyResult Invalid(string message, GardeLogIssueKind issueKind) => new()
    {
        Ok = false,
        IssueKind = issueKind,
        IssueCount = 1,
        Message = message,
    };

    private sealed class RecordMetadataIdComparer : IComparer<RecordMetadata>
    {
        public static RecordMetadataIdComparer Instance { get; } = new();

        public int Compare(RecordMetadata left, RecordMetadata right) => left.Id.CompareTo(right.Id);
    }
}
