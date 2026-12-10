"""Power-on must return to the game by itself (BrainRing 530 audit).

Before 530 the lamp always booted in lamp (ambient) mode and only a button press
entered the quiz, so a power loss in the middle of a match needed a press before
the saved game came back. RuntimeSetup must restore the classic and Arena
journals first and then enter the quiz, before inputs and radios start.
"""
from pathlib import Path
import re

setup = (Path(__file__).resolve().parents[1] / "src/runtime/RuntimeSetup.cpp").read_text()
body = setup[setup.index("void setup()"):]

def at(pattern):
    m = re.search(pattern, body)
    assert m, "missing in setup(): " + pattern
    return m.start()

restore_classic = at(r"restoreClassicProgress\(")
restore_arena = at(r"restoreArenaProgress\(")
enter = at(r"\benterQuiz\(")
inputs = at(r"attachInterruptArg\(")
radios = at(r"initializeWireless\(\)")
lamp_forced = [m.start() for m in re.finditer(r"core\.lamp\.mode\s*=\s*true\s*;", body)]

assert restore_classic < restore_arena < enter, "quiz entry must follow both journal restores"
assert enter < inputs and enter < radios, "quiz entry must precede inputs and radios"
assert all(i < enter for i in lamp_forced), "nothing may force lamp mode after the quiz entry"
print("PASS power-on enters the quiz after restoring the saved game, before inputs and radios")
