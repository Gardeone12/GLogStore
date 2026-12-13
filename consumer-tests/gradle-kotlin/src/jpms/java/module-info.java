module smoke.factories {
    requires ru.glog.api;
    requires kotlin.stdlib;
    provides ru.glog.GlogProvider with smoke.Factories.First, smoke.Factories.Second;
}
