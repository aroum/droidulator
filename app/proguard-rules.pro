# JNI reads the native pointer by name with GetFieldID.
-keepclassmembers class com.cardputer.cardulator.CardulatorEngine {
    long nativeHandle;
}

# JNI looks up these classes and their constructors by name.
-keep class com.cardputer.cardulator.NativeValue {
    <init>(java.lang.String, double, double[]);
}
-keep class com.cardputer.cardulator.NativeFormula {
    <init>(java.lang.String, java.lang.String[], java.lang.String);
}
-keep class com.cardputer.cardulator.NativePlotLine {
    <init>(double[], double[], int, java.lang.String);
    double[] x;
    double[] y;
    int color;
    java.lang.String linestyle;
}
