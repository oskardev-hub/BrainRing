Import('env')
import os
import shutil

# copy WLED00/my_config_sample.h to WLED00/my_config.h
if os.path.isfile("backends/wled/my_config.h"):
    print ("*** use existing my_config.h ***")
else: 
    shutil.copy("backends/wled/my_config_sample.h", "backends/wled/my_config.h")
