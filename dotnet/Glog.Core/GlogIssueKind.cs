namespace Glog.Core;

/// <summary>Identifies the first format issue found by verification.</summary>
public enum GlogIssueKind
{
    None,
    InvalidMagic,
    UnsupportedVersion,
    InvalidId,
    DuplicateId,
    NonMonotonicId,
    PartialLastRecord,
    InvalidLength,
    CrcMismatch,
    IndexCorrupt,
    IndexOutOfSync,
}
