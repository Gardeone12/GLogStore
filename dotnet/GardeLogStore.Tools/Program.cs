using GardeLogStore.Core;

static void PrintUsage()
{
    Console.Error.WriteLine("Usage:");
    Console.Error.WriteLine("  dotnet run -- verify <directory> <name>");
    Console.Error.WriteLine("  dotnet run -- paths <directory> <name>");
}

if (args.Length < 3)
{
    PrintUsage();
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
        PrintUsage();
        return 1;
}
