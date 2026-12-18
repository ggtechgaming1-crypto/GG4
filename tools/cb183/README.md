# CB183 marker compatibility

The Bionic library from the original build 183 registered sceGnmInsertSetColorMarker as an argument-free stub. The fallback keeps the reserved PM4 packet length and uses the existing four-argument color marker adapter. It emits an untagged NOP for this debug marker. The GPU wait path remains unchanged.

The packaged library already includes this change. The loader verifies its SHA-256 before extraction. Do not apply the change twice. For a local audit with the exact original library, put that file in this directory as original.so and run compile.py with Python and LLVM 19, then verify_native.py with GNU binutils. Mismatched libraries are rejected. The verifier checks instruction behavior using a limited model. Android testing remains necessary.

Run the packet test on a Linux host with g++.

```sh
g++ -std=c++20 -Iheaders -O2 -fsanitize=undefined packet.cpp -o packet-test
./packet-test
```

The headers come from zenithblue-oss/shadps4-arm64, revision be6bc2e. The prebuilt Bionic runtime derives from JICA98/Bachata-S4 v0.2.8. The original frontend revision was 13f2a8a0f83686473a4a53576af5ed3f04c9f797.
