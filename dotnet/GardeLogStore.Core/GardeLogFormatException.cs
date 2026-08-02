namespace GardeLogStore.Core;

/// <summary>Reports a structurally invalid or corrupted GardeLogStore file.</summary>
public sealed class GardeLogFormatException : Exception
{
    /// <summary>Gets the machine-readable issue category.</summary>
    public GardeLogIssueKind IssueKind { get; }

    /// <summary>Creates a format exception.</summary>
    public GardeLogFormatException(string message, GardeLogIssueKind issueKind = GardeLogIssueKind.InvalidLength)
        : base(message)
    {
        IssueKind = issueKind;
    }

    /// <summary>Creates a format exception with its underlying cause.</summary>
    public GardeLogFormatException(
        string message,
        Exception innerException,
        GardeLogIssueKind issueKind = GardeLogIssueKind.InvalidLength)
        : base(message, innerException)
    {
        IssueKind = issueKind;
    }
}
