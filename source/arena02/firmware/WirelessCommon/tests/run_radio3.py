from pathlib import Path
import subprocess,tempfile
base=Path(__file__).resolve().parent
for name in ['runtime_test.py','sender_test.py','wireless_input_test.py']:
 subprocess.run(['python3',str(base/name)],check=True)
with tempfile.TemporaryDirectory() as tmp:
 for source in sorted(base.glob('*_test.cpp')):
  binary=Path(tmp)/source.stem
  subprocess.run(['g++','-std=c++11','-O2',str(source),'-o',str(binary)],check=True)
  subprocess.run([str(binary)],check=True)
