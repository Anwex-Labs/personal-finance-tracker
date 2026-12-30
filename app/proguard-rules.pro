# R8 rules for the release build (app/build.gradle.kts, buildTypes.release).
#
# Deliberately empty of -keep rules. AGP already keeps what the manifest and resources reference
# (MainActivity), and the libraries on the release runtime classpath (Compose, activity-compose)
# ship their own consumer rules. Add a rule only for something R8 reports as missing or the
# release smoke test shows broken, and comment it with the reason.
#
# Room (A4a) needs none: room-runtime's consumer rule keeps every RoomDatabase subclass and its
# constructor (Room loads the generated PftDatabase_Impl by name), and verifyReleaseShrink checks
# that PftDatabase_Impl really survives under its own name. Room entities and DAOs are reached
# through generated code that R8 can see, so they need no rule.
#
# SQLCipher (A4b; sqlcipher-android 4.17.0 since H-pins). libsqlcipher.so finds its Java classes,
# methods and fields by name through JNI, where R8 cannot see the callers. The AAR's own proguard.txt,
# which AGP merges automatically, already covers that:
#   -keep,includedescriptorclasses class|interface net.zetetic.database.** { *; }
#   -keepclasseswithmembernames class net.zetetic.database.** { native <methods>; }
#   -dontwarn net.zetetic.database.**  : hides R8's missing-class warnings for SQLCipher, so only a
#                                        runtime test can show a missing class.
#   -keepattributes *Annotation*       : applies to the whole app, not only to SQLCipher.
# So the rule below is redundant while the AAR's rules stand. Measured cost: 0 bytes. A release build
# without it has a byte-identical classes.dex (PFT-H3c, 2026-12-30; first seen 2026-12-27), so
# narrowing it cannot shrink anything. It stays as the app's own statement of what must survive if the
# library's rules change (plan 2026-12-26 slice H, HD13).
-keep class net.zetetic.database.** { *; }
