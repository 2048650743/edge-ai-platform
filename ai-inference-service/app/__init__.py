import os
import sys

# Add app/ directory to sys.path so model modules can import
# from layers.xxx, models.xxx, utils.xxx directly (as they would
# when running from the app/ directory)
_app_dir = os.path.dirname(os.path.abspath(__file__))
if _app_dir not in sys.path:
    sys.path.insert(0, _app_dir)
