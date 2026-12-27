package android.content.pm;

public class PackageManager {
    public static class NameNotFoundException extends Exception { }
    public PackageInfo getPackageInfo(String pkg, int flags) {
        PackageInfo i = new PackageInfo();
        i.versionName = "1.2.3";
        return i;
    }
}
