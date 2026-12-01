# Host checks

Compile and execute each `*.cpp` separately using `g++ -std=c++17 -O2`.
The headers resolve to the canonical BrainRing usermod one level above this folder.

`wled_profiles_test.cpp` tests the current WLED protocol, persistence and legacy migration.
Legacy MiniEffects mathematical helpers remain for regression tests; the live firmware renders through WLED in `LedOutput.cpp`.
Python runtime harnesses were inherited from the original standalone firmware and are reference harnesses, not validation of the new WLED adapter.
