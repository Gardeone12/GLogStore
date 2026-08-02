using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using GardeLogStore.Core;
using Microsoft.VisualStudio.TestTools.UnitTesting;

namespace GardeLogStore.Tests;

[TestClass]
public sealed class GardeLogStoreClientTests
{
    private static string Vectors => Path.Combine(AppContext.BaseDirectory, "test-vectors");

    [TestMethod]
    public void BasicVectorVerifiesAndReadsRecords()
    {
        var client = Client("basic");

        var result = client.Verify();
        var records = client.ReadLast(10);

        Assert.IsTrue(result.Ok, result.Message);
        Assert.AreEqual(2L, result.RecordCount);
        Assert.AreEqual(2, records.Count);
        Assert.AreEqual("hello", Encoding.UTF8.GetString(records[0].Payload));
        Assert.AreEqual(2L, client.ReadById(2)!.Id);
        Assert.IsNull(client.ReadById(3));
    }

    [TestMethod]
    public void SparseIdsUseBinarySearchAndRangeLowerBound()
    {
        var client = Client("sparse-ids");

        Assert.IsNull(client.ReadById(2));
        Assert.AreEqual(10L, client.ReadById(10)!.Id);
        CollectionAssert.AreEqual(
            new long[] { 10, 1_000 },
            client.ReadRange(2, 10).Select(record => record.Id).ToArray());
    }

    [TestMethod]
    public void AllSharedVectorsMatchExpectedJson()
    {
        var manifest = ReadManifest();
        var actualNames = Directory.EnumerateDirectories(Vectors)
            .Where(path => File.Exists(Path.Combine(path, "expected.json")))
            .Select(path => Path.GetFileName(path)!)
            .OrderBy(name => name)
            .ToArray();
        CollectionAssert.AreEqual(manifest.Select(vector => vector.Name).OrderBy(name => name).ToArray(), actualNames);

        foreach (var vector in manifest)
        {
            var name = vector.Name;
            Assert.IsTrue(File.Exists(Path.Combine(Vectors, name, "store.glog")), $"{name}: missing store.glog");
            Assert.IsTrue(File.Exists(Path.Combine(Vectors, name, "store.gidx")), $"{name}: missing store.gidx");
            var expected = JsonSerializer.Deserialize<ExpectedVector>(
                File.ReadAllText(Path.Combine(Vectors, name, "expected.json")),
                new JsonSerializerOptions { PropertyNameCaseInsensitive = true })!;
            Assert.AreEqual(vector.Valid, expected.Valid, $"{name}: manifest validity differs from expected.json");
            Assert.AreEqual(vector.ExpectedError, expected.ExpectedError,
                $"{name}: manifest error differs from expected.json");
            var client = Client(name);
            var result = client.Verify();
            Assert.AreEqual(vector.Valid, result.Ok, $"{name}: {result.Message}");
            if (vector.Valid)
            {
                Assert.AreEqual(GardeLogIssueKind.None, result.IssueKind, name);
                var records = client.ReadRange(expected.Records.Count == 0 ? 1 : expected.Records[0].Id,
                    expected.Records.Count);
                Assert.AreEqual(expected.Records.Count, records.Count, $"{name} record count");
                for (var ordinal = 0; ordinal < records.Count; ordinal++)
                {
                    var wanted = expected.Records[ordinal];
                    var actual = records[ordinal];
                    Assert.AreEqual(wanted.Id, actual.Id, $"{name} id {ordinal}");
                    Assert.AreEqual(wanted.TimestampMillis, actual.TimestampMillis, $"{name} timestamp {ordinal}");
                    Assert.AreEqual(wanted.Type, actual.Type, $"{name} type {ordinal}");
                    Assert.AreEqual(wanted.Flags, actual.Flags, $"{name} flags {ordinal}");
                    CollectionAssert.AreEqual(Convert.FromBase64String(wanted.PayloadBase64), actual.Payload,
                        $"{name} payload {ordinal}");
                }
            }
            else
            {
                Assert.AreEqual(1, result.IssueCount, name);
                Assert.AreEqual(vector.ExpectedError, IssueName(result.IssueKind), $"{name}: {result.Message}");
            }
        }
    }

    [TestMethod]
    public void UnsafeNamesCannotEscapeDirectory()
    {
        Assert.ThrowsException<ArgumentException>(() => new GardeLogStoreClient(Vectors, "../basic/store"));
        Assert.ThrowsException<ArgumentException>(() => new GardeLogStoreClient(Vectors, "C:test"));
        Assert.ThrowsException<ArgumentException>(() => new GardeLogStoreClient(Vectors, ".."));
    }

    [TestMethod]
    public void CancellationIsObserved()
    {
        using var cancellation = new CancellationTokenSource();
        cancellation.Cancel();
        Assert.ThrowsException<OperationCanceledException>(
            () => Client("basic").ReadLast(10, cancellation.Token));
    }

    private static GardeLogStoreClient Client(string vectorName) =>
        new(Path.Combine(Vectors, vectorName), "store");

    private static string IssueName(GardeLogIssueKind kind) =>
        Regex.Replace(kind.ToString(), "([a-z0-9])([A-Z])", "$1_$2").ToUpperInvariant();

    private static IReadOnlyList<ManifestVector> ReadManifest()
    {
        var path = Path.Combine(Vectors, "manifest.tsv");
        var entries = new List<ManifestVector>();
        var names = new HashSet<string>(StringComparer.Ordinal);
        var lineNumber = 0;
        foreach (var line in File.ReadLines(path))
        {
            lineNumber++;
            if (line.Length == 0 || line.StartsWith('#'))
            {
                continue;
            }

            var columns = line.Split('\t');
            Require(columns.Length == 3, path, lineNumber, "expected exactly three TAB-separated columns");
            var name = columns[0];
            Require(Regex.IsMatch(name, @"\A[a-z0-9][a-z0-9-]*\z", RegexOptions.CultureInvariant),
                path, lineNumber, "unsafe fixture directory name");
            Require(names.Add(name), path, lineNumber, $"duplicate fixture '{name}'");
            var valid = columns[1] switch
            {
                "true" => true,
                "false" => false,
                _ => throw ManifestError(path, lineNumber, "valid must be exactly true or false"),
            };
            string? expectedError;
            if (valid)
            {
                Require(columns[2] == "-", path, lineNumber, "valid fixtures must use - for expectedError");
                expectedError = null;
            }
            else
            {
                Require(Regex.IsMatch(columns[2], @"\A[A-Z][A-Z0-9_]*\z", RegexOptions.CultureInvariant),
                    path, lineNumber, "invalid fixture error must match [A-Z][A-Z0-9_]*");
                expectedError = columns[2];
            }
            entries.Add(new ManifestVector(name, valid, expectedError));
        }
        Require(entries.Count > 0, path, lineNumber, "manifest contains no fixtures");
        return entries;
    }

    private static void Require(bool condition, string path, int lineNumber, string message)
    {
        if (!condition)
        {
            throw ManifestError(path, lineNumber, message);
        }
    }

    private static InvalidDataException ManifestError(string path, int lineNumber, string message) =>
        new($"Invalid fixture manifest {path}:{lineNumber}: {message}.");

    private sealed record ManifestVector(string Name, bool Valid, string? ExpectedError);

    private sealed class ExpectedVector
    {
        public bool Valid { get; init; }
        public string? ExpectedError { get; init; }
        public List<ExpectedRecord> Records { get; init; } = [];
    }

    private sealed class ExpectedRecord
    {
        public long Id { get; init; }
        public long TimestampMillis { get; init; }
        public int Type { get; init; }
        public int Flags { get; init; }
        public string PayloadBase64 { get; init; } = string.Empty;
    }
}
