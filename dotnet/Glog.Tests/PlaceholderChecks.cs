using Glog.Core;

namespace Glog.Tests;

public static class PlaceholderChecks
{
    public static bool MissingFileDoesNotVerify()
    {
        var client = new GlogClient(".", "history-that-does-not-exist");
        return !client.Verify().Ok;
    }
}
