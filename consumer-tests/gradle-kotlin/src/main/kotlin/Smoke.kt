import ru.garde.logstore.GardeLogStore
import java.nio.file.Path

fun main() {
    GardeLogStore.open(Path.of(System.getenv("GLOGSTORE_TEST_DIR"))).use { store ->
        val id = store.appendText(text = "hello")
        check(store.readById(id)?.payload?.decodeToString() == "hello")
    }
}
