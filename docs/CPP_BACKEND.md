# C++ reader (experimental)

`native/cpp-wrapper` is a C++17 move-only RAII wrapper over the C reader. The
constructor opens and validates GLOG, the destructor releases the C handle, and
errors become `GardeLogError`. It exposes verify, size, optional lookup, range,
and tail reads using standard containers. Store names are restricted to a safe
filename component. CTest consumes the shared vectors.
