using GardeLogStore.Core;

namespace GardeLogStore.Tests;

public static class PlaceholderChecks
{
    public static bool MissingFileDoesNotVerify()
    {
        var client = new GardeLogStoreClient(".", "history-that-does-not-exist");
        return !client.Verify().Ok;
    }
}
