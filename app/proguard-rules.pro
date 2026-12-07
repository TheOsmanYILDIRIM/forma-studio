# Firebase component registrars are discovered reflectively by ML Kit.
-keep class * implements com.google.firebase.components.ComponentRegistrar { public <init>(); }
