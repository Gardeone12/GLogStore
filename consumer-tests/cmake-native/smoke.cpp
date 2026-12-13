#include <gardelogstore/GardeLogStore.hpp>

int main(int argc, char **argv) {
    if (argc != 2) return 1;
    gardelogstore::GardeLogStore store(argv[1], "store");
    return store.verify() && store.size() == 2 ? 0 : 1;
}
