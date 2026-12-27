package android.net;

public class ConnectivityManager {
    public static class NetworkCallback {
        public void onLinkPropertiesChanged(Network n, LinkProperties lp) { }
        public void onLost(Network n) { }
    }
    public void registerDefaultNetworkCallback(NetworkCallback c) { }
}
