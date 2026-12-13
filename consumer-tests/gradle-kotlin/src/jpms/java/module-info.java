module smoke.factories {
    requires ru.garde.logstore.api;
    requires kotlin.stdlib;
    provides ru.garde.logstore.GardeLogStoreProvider with smoke.Factories.First, smoke.Factories.Second;
}
