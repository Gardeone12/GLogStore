using GardeLogStore.Core;

static void PrintUsage(TextWriter output)
{
    output.WriteLine("glogstore-dotnet verify <directory> <name>");
    output.WriteLine("glogstore-dotnet paths <directory> <name>");
}

if (args is ["--help"] or ["-h"])
{
    PrintUsage(Console.Out);
    return 0;
}

if (args.Length < 3)
{
    PrintUsage(Console.Error);
    return 1;
}

var command = args[0];
var client = new GardeLogStoreClient(args[1], args[2]);

switch (command)
{
    case "verify":
    {
        var result = client.Verify();
        Console.WriteLine($"{(result.Ok ? "OK" : "FAILED")}: {result.Message}");
        return result.Ok ? 0 : 2;
    }
    case "paths":
        Console.WriteLine(client.GlogPath);
        Console.WriteLine(client.GidxPath);
        return 0;
    default:
        PrintUsage(Console.Error);
        return 1;
}
