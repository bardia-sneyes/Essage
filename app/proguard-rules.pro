# Keep rules go here once dependencies need them.

# The widget's buttons are created by class name (Glance's own rule keeps the class, but R8 full
# mode can still drop the constructor).
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }
