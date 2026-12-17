Third-party parts of the APK, used by build.ps1 (offline speech recognition).

vosk-android-0.3.75\   https://repo1.maven.org/maven2/com/alphacephei/vosk-android/0.3.75/vosk-android-0.3.75.aar
                       Apache License 2.0. Unzipped AAR: classes.jar + jni\<abi>\libvosk.so
jna-5.18.1\            https://repo1.maven.org/maven2/net/java/dev/jna/jna/5.18.1/jna-5.18.1.aar
                       Apache License 2.0 / LGPL 2.1. Unzipped AAR: classes.jar + jni\<abi>\libjnidispatch.so
vosk-model-tr\         https://alphacephei.com/vosk/models/vosk-model-small-tr-0.3.zip
                       Apache License 2.0. Small Turkish model (~60 MB unpacked).
download\              The original downloaded files (SHA-1 of the AARs checked against Maven Central, 2026-12-13).

If the model changes, also change the uuid text in build.ps1 so phones copy the new model.
