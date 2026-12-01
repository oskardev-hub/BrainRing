from pathlib import Path
import subprocess,tempfile
base=Path(__file__).resolve().parent
for name in ['manual_runtime_test.py','universal_sender_test.py','wireless_input_test.py']:
 subprocess.run(['python3',str(base/name)],check=True)
with tempfile.TemporaryDirectory() as d:
 for name in ['manual_pairing_test.cpp','host_light_test.cpp']:
  binary=Path(d)/name
  subprocess.run(['g++','-std=c++11',str(base/name),'-o',str(binary)],check=True)
  subprocess.run([str(binary)],check=True)
