"""Enable LTO at both compilation and final link, keeping the installed layout.

Arduino-ESP32's link defaults contain -fno-lto, which otherwise makes a build
with -flto compile successfully and then fail to link its bitcode objects.
"""
Import("env")
env.Replace(LINKFLAGS=[flag for flag in env.get("LINKFLAGS", []) if flag != "-fno-lto"])
env.AppendUnique(LINKFLAGS=["-flto"])
