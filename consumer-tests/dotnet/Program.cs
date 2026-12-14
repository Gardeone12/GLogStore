using Glog.Core;

var result = new GlogClient(args[0], "store").Verify();
if (!result.Ok || result.RecordCount != 2)
    throw new System.InvalidOperationException(result.Message);
