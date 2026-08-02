namespace GardeLogStore.Core;

/// <summary>Describes a full data-and-index verification.</summary>
public sealed class GardeLogVerifyResult
{
    /// <summary>Gets whether verification completed without an issue.</summary>
    public bool Ok { get; init; }

    /// <summary>Gets the first machine-readable issue category.</summary>
    public GardeLogIssueKind IssueKind { get; init; }

    /// <summary>Gets the number of reported issues.</summary>
    public int IssueCount { get; init; }

    /// <summary>Gets the number of verified data records.</summary>
    public long RecordCount { get; init; }

    /// <summary>Gets the number of verified index entries.</summary>
    public long IndexEntryCount { get; init; }

    /// <summary>Gets the verification summary.</summary>
    public string? Message { get; init; }
}
