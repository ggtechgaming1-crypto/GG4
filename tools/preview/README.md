# Preview packaging

The first GG4 binary was produced from the exact CB183 test build. These utilities document its packaging independently of the Gradle development build. They only accept the pinned input and use a temporary debug signature. The package name, authority and display strings are updated. The Java class names, all native binaries and the existing game directory are preserved.

Run from this directory with the exact input as CB183.apk using Python 3 and cryptography. Run python3 assemble.py and python3 verify.py. Verify checks the DEX string map, resources, manifest, signature and all unchanged archive entries. Packaging again generates a different signing identity. Do not replace the pinned baseline with this output.
