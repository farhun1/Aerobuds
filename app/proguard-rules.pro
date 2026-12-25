# Release builds carry no verbose, debug or info logging, from the app or its libraries.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
