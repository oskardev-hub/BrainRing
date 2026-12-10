"""Deterministic firmware gzip bytes without changing the shared web content.

The compressor is a build-only dependency. Import it lazily so Android asset
exports, which use the same minified content without gzip, do not require it.
"""

ZOPFLI_VERSION = "0.4.0"
ITERATIONS = 15


def compress(data: bytes) -> bytes:
    try:
        import zopfli
        import zopfli.gzip
    except ImportError as error:
        raise RuntimeError(
            "Firmware web compression requires zopfli==" + ZOPFLI_VERSION +
            ". Run python3 -m pip install -r tools/requirements-web.txt "
            "in the BrainRing firmware directory."
        ) from error
    if zopfli.__version__ != ZOPFLI_VERSION:
        raise RuntimeError(
            "Firmware web compression requires zopfli==" + ZOPFLI_VERSION +
            "; found " + zopfli.__version__ +
            ". Install tools/requirements-web.txt before regenerating assets."
        )
    packed = zopfli.gzip.compress(data, numiterations=ITERATIONS)
    # Zopfli uses mtime=0 and no filename. Pin the OS byte as well, matching
    # the existing operator gzip convention regardless of the build host.
    return packed[:9] + b"\x03" + packed[10:]
