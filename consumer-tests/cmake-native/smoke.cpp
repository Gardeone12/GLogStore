#include <glog/Glog.hpp>

int main(int argc, char **argv) {
    if (argc != 2) return 1;
    glog::Glog store(argv[1], "store");
    return store.verify() && store.size() == 2 ? 0 : 1;
}
