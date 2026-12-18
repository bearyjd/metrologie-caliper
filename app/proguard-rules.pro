# R8 keep rules for the release build (D1). Only rules shown to be needed belong here.
#
# There are none yet, on evidence: the foss release (minify + resource shrinking, proguard-android-optimize.txt)
# was run end to end on a Pixel 8 Pro with no crash, ClassNotFoundException, NoSuchMethodError or
# serialization error in logcat (docs/STATUS.md, D1), and R8 wrote no missing_rules.txt. The reasons it needs none:
#  - no ServiceLoader, Class.forName or resource lookup by name in the app code (checked by grep);
#  - kotlinx.serialization (project, core:model) ships consumer rules and generated serializers are kept by them;
#  - Compose, CameraX and Okio ship their own consumer rules;
#  - BuildConfig.FLAVOUR is read directly, and persisted enum names are written through serializers, not reflection.
# The arcore flavour (opt-in online assist) was NOT built or run in release; check it before shipping that flavour.
# If a future change breaks the release build, add the narrowest rule here and put the stack trace in STATUS.md.
