from pathlib import Path
import hashlib
Import('env')
root=Path(env.subst('$PROJECT_DIR'))/'src/runtime'
files=['ControllerCore.h','ScoreJournal.h','MiniState.h','LampState.h','EffectProfile.h','DesktopWifi.cpp','ManagedCheckpoint.h','ManagedCheckpointLegacy.h','ArenaTournament.h']
abi=hashlib.sha256(b''.join((root/name).read_bytes() for name in files)).hexdigest()[:32]
# Exact reviewed equivalent layout: only methods added, no data members.
# Unknown source changes retain their own ABI and are rejected.
compatible_layouts={"9c5ac35b037bdb51efff472d33dfd8ae":"90581a45fe2fabcfcf4e4255d59ec8a5","103d928af8d374dbc15acee5c70af7a1":"4dbfe4424282523bcdbd8c96d34bd66b","7bc69a11175c9054f6e68c33f56e1d8a":"ee5c453aaaaa3223a127da03cf7f0ac4"}
# Desktop input guards change no persisted fields or checkpoint import/export.
compatible_layouts["73119bf355d53ba4528f2f433fe2647e"]="90581a45fe2fabcfcf4e4255d59ec8a5"
# Shared classic UDP adds a volatile receipt and keeps the persisted layout.
compatible_layouts["6396a2d22b87d6b70329989486df3727"]="90581a45fe2fabcfcf4e4255d59ec8a5"
# Desktop checkpoint serialization is unchanged by deferred classic receipts.
compatible_layouts["47a69432438a3bdbdf1766a9fe95eab6"]="90581a45fe2fabcfcf4e4255d59ec8a5"
# Public read-only requests change no checkpoint fields or import/export.
compatible_layouts["9d366edf42889c03828caec9a2ed2f56"]="90581a45fe2fabcfcf4e4255d59ec8a5"
# Durable receipt is outside ControllerCore and the managed desktop checkpoint.
compatible_layouts["5a6772e3274901151a9e95afc247f25f"]="90581a45fe2fabcfcf4e4255d59ec8a5"
# Score history wire encoder changes no stored layout.
compatible_layouts["de614f0a606221af5bbb63933b7b8b12"]="f9a821cbe058278576eb9b98daffe74d"
# Import marker spelling only; stored layout and codec are unchanged.
compatible_layouts["bb91f810442ab305f67bf9347caa7ffc"]="f9a821cbe058278576eb9b98daffe74d"
# Arena admission rejects commands before mutation; the desktop checkpoint codec is unchanged.
compatible_layouts["1baa34678a1e7d34820e0e2771ea40e3"]="a10ac9e64cf279fb1fcbfd6347a5eb5c"
# 532 synchronizes the next press timer while reading. Only the sync method
# changes; all 531 Core/Arena members and BRGAME03 codec bytes are identical.
compatible_layouts["4942eef9046a2d934f28d7eea0612dd3"]="65728fd8114ff198de568a6075f09f27"
# 533 changes Classic roster/Retry methods and the existing team-name admission
# bound only. No Core/Arena member or BRGAME03 codec byte changes. The separate
# BRS2 scenario envelope is never captured by this maintenance codec: active
# generic sessions explicitly block activation until the operator closes them.
compatible_layouts["0bb2664e753f8dbd5f25e8378f686020"]="65728fd8114ff198de568a6075f09f27"
# The closed-hall policy adds only static data/methods to ControllerCore.
# Its durable marker is in BRS2, outside the raw BRGAME03 checkpoint.
compatible_layouts["890c75c79039c8a1ad43a679b5ea0c72"]="a058f1e9363b90c1c5dea589271840a2"
# 2160072 adds behaviour only: Arena undo returns a bought card, an expired timer
# restarts on extend, the input round lapses after 60 s and the desktop reply
# hides the session from non-owners. No Core/Arena member or BRGAME03 byte changes.
compatible_layouts["ce633a2f8a6ce33b6481d492f7a130f9"]="a058f1e9363b90c1c5dea589271840a2"
# 2160075 changes only the RGB output method. The stored layout and codec are unchanged.
compatible_layouts["d35a0414f617d524b4fb021cefd77f31"]="a058f1e9363b90c1c5dea589271840a2"
# 2160079 adds the staged-final light rule as static data and methods only.
# No Core/Arena member or BRGAME03 codec byte changes.
compatible_layouts["bfb49fbe4e0ce9377592e8591d14d219"]="a058f1e9363b90c1c5dea589271840a2"
abi=compatible_layouts.get(abi,abi)
header=root/'CheckpointAbi.h' 
content='#pragma once\n#define BRAINRING_CHECKPOINT_ABI "'+abi+'"\n'
if not header.exists() or header.read_text()!=content:header.write_text(content)
