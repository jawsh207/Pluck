# R8 rules for release builds. The app's own code uses no reflection.

# NewPipe Extractor runs YouTube's player JavaScript in Rhino, which loads its classes by name.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
# Rhino and the extractor refer to desktop Java classes Android doesn't have; they're never used.
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-dontwarn javax.annotation.**
# The extractor finds the "time ago" wording for each language by class name.
-keep class org.schabi.newpipe.extractor.timeago.patterns.** { *; }
# YouTube's player requests are protobuf messages; protobuf-lite reads their fields by reflection.
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }

# Room creates the generated database through its no-argument constructor.
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# A playback error's cause is rebuilt by the media session from its class name and message, so
# the lookup error keeps its name-and-message constructor.
-keep class app.music.pluck.player.AudioLookupException { <init>(java.lang.String); }
