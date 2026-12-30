# Called or made by name from the Rust library (native/src/jni_api.rs).
-keep class com.virgobit.mytranslator.engine.EngineException { <init>(java.lang.String); }
-keep class com.virgobit.mytranslator.engine.Native { native <methods>; }
-keep interface com.virgobit.mytranslator.engine.AudioSource { *; }
-keep interface com.virgobit.mytranslator.engine.ConversationSink { *; }
-keepclassmembers class * implements com.virgobit.mytranslator.engine.AudioSource { short[] next(); }
-keepclassmembers class * implements com.virgobit.mytranslator.engine.ConversationSink { void on*(...); }
