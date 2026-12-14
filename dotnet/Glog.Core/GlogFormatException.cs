namespace Glog.Core;

/// <summary>Reports a structurally invalid or corrupted Glog file.</summary>
public sealed class GlogFormatException : Exception
{
    /// <summary>Gets the machine-readable issue category.</summary>
    public GlogIssueKind IssueKind { get; }

    /// <summary>Creates a format exception.</summary>
    public GlogFormatException(string message, GlogIssueKind issueKind = GlogIssueKind.InvalidLength)
        : base(message)
    {
        IssueKind = issueKind;
    }

    /// <summary>Creates a format exception with its underlying cause.</summary>
    public GlogFormatException(
        string message,
        Exception innerException,
        GlogIssueKind issueKind = GlogIssueKind.InvalidLength)
        : base(message, innerException)
    {
        IssueKind = issueKind;
    }
}
