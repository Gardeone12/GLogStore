package smoke;

import java.nio.file.Path;
import ru.garde.logstore.GardeLogStore;
import ru.garde.logstore.GardeLogStoreProvider;
import ru.garde.logstore.core.LogStoreOptions;

public class Factories {
    // Both factories declare the SPI interface as their return type.
    public static class First {
        public static GardeLogStoreProvider provider() {
            return (directory, name, options) -> { throw new AssertionError("First provider was selected"); };
        }
    }

    public static class Second {
        public static GardeLogStoreProvider provider() {
            return (directory, name, options) -> { throw new AssertionError("Second provider was selected"); };
        }
    }

    public static void main(String[] args) {
        try {
            GardeLogStore.open(Path.of(System.getenv("GLOGSTORE_TEST_DIR")), "conflict", new LogStoreOptions());
        } catch (IllegalStateException expected) {
            if (!expected.getMessage().contains("Multiple GardeLogStore file providers")) throw expected;
            return;
        }
        throw new AssertionError("Expected a provider conflict");
    }
}
