package de.example.tvremote;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.DatagramPacket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Findet TVs im WLAN per UPnP/SSDP-Multicast (239.255.255.250:1900)
 * und steuert sie als UPnP-Control-Point über SOAP (M-DMR / RenderingControl).
 * Funktioniert mit den meisten Samsung-/LG-/Sony-TVs im selben Netzwerk.
 */
public class TvController {

    public interface Callback {
        void onDeviceFound(TvDevice device);
        void onScanFinished(int foundCount);
        void onError(String message);
    }

    private static final String TAG = "TvController";
    private static final int SSDP_PORT = 1900;
    private static final String SSDP_ADDR = "239.255.255.250";

    private final Context context;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile boolean scanning = false;

    public TvController(Context ctx) { this.context = ctx; }

    public boolean isScanning() { return scanning; }

    /** Startet SSDP-Scan im Hintergrund. */
    public void scan(final Callback cb) {
        if (scanning) return;
        scanning = true;
        // Multicast-Lock halten, damit Android Antworten nicht verwirft
        WifiManager wifi = (WifiManager) context.getApplicationContext()
                .getSystemService(Context.WIFI_SERVICE);
        final WifiManager.MulticastLock lock =
                wifi != null ? wifi.createMulticastLock("tvscan") : null;
        try { if (lock != null) lock.acquire(); } catch (Exception ignored) {}

        executor.execute(() -> {
            final Map<String, String> locations = new HashMap<>(); // usn -> location
            try {
                java.net.MulticastSocket mcast = new java.net.MulticastSocket();
                mcast.setSoTimeout(4000);
                mcast.setTimeToLive(4);
                byte[] msg =
                        ("M-SEARCH * HTTP/1.1\r\n" +
                         "HOST: " + SSDP_ADDR + ":" + SSDP_PORT + "\r\n" +
                         "MAN: \"ssdp:discover\"\r\n" +
                         "MX: 3\r\n" +
                         "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n" +
                         "\r\n").getBytes(StandardCharsets.UTF_8);
                InetAddress group = InetAddress.getByName(SSDP_ADDR);
                // Mehrere Send-Versuche erhöhen die Trefferquote
                for (int i = 0; i < 3; i++) {
                    mcast.send(new DatagramPacket(msg, msg.length, group, SSDP_PORT));
                    Thread.sleep(700);
                }
                byte[] buf = new byte[4096];
                long end = System.currentTimeMillis() + 4000;
                while (System.currentTimeMillis() < end) {
                    try {
                        DatagramPacket p = new DatagramPacket(buf, buf.length);
                        mcast.receive(p);
                        String resp = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                        String loc = header(resp, "LOCATION");
                        String usn = header(resp, "USN");
                        if (loc != null && loc.startsWith("http")) {
                            locations.put(usn != null ? usn : loc, loc);
                        }
                    } catch (SocketTimeoutException ste) {
                        break;
                    }
                }
                mcast.close();
            } catch (Exception e) {
                Log.e(TAG, "SSDP-Fehler", e);
            }

            int count = 0;
            for (String loc : locations.values()) {
                try {
                    TvDevice dev = describe(loc);
                    if (dev != null) {
                        count++;
                        final TvDevice f = dev;
                        ui.post(() -> cb.onDeviceFound(f));
                    }
                } catch (Exception e) {
                    Log.w(TAG, "describe fehlgeschlagen: " + loc, e);
                }
            }
            final int fc = count;
            if (lock != null) { try { lock.release(); } catch (Exception ignored) {} }
            scanning = false;
            ui.post(() -> cb.onScanFinished(fc));
        });
    }

    private static String header(String resp, String name) {
        for (String line : resp.split("\r?\n")) {
            if (line.toUpperCase().startsWith(name.toUpperCase() + ":")) {
                return line.substring(line.indexOf(':') + 1).trim();
            }
        }
        return null;
    }

    /** Holt das Device-Description-XML und extrahiert Name + Steuer-URLs. */
    private TvDevice describe(String location) throws Exception {
        String xml = httpGet(location);
        String friendly = between(xml, "<friendlyName>", "</friendlyName>");
        String controlUrl = firstRenderingControlUrl(xml);
        String avTransport = firstAvTransportUrl(xml);
        if (controlUrl == null && avTransport == null) return null;
        // Basis-URL aus Location ableiten
        int idx = location.indexOf('/', location.indexOf("//") + 2);
        String base = idx > 0 ? location.substring(0, idx) : location;
        return new TvDevice(
                friendly != null ? friendly : "TV",
                joinBase(base, controlUrl),
                joinBase(base, avTransport));
    }

    /** Gibt die erste RenderingControl-ControlURL zurück, die auf einen TCP-Port zeigt. */
    private static String firstRenderingControlUrl(String xml) {
        return pickServiceControlUrl(xml, "RenderingControl");
    }

    private static String firstAvTransportUrl(String xml) {
        return pickServiceControlUrl(xml, "AVTransport");
    }

    private static String pickServiceControlUrl(String xml, String serviceTypeKeyword) {
        try {
            int pos = 0;
            while ((pos = xml.indexOf("<service>", pos)) >= 0) {
                int end = xml.indexOf("</service>", pos);
                if (end < 0) break;
                String svc = xml.substring(pos, end);
                String type = between(svc, "<serviceType>", "</serviceType>");
                String url = between(svc, "<controlURL>", "</controlURL>");
                if (type != null && type.contains(serviceTypeKeyword) && url != null) {
                    return url;
                }
                pos = end;
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static String joinBase(String base, String path) {
        if (path == null) return null;
        if (path.startsWith("http")) return path;
        if (!path.startsWith("/")) path = "/" + path;
        return base + path;
    }

    // ---------- SOAP-Steuerung ----------

    public void sendKey(TvDevice dev, final String key) {
        if (dev.rcUrl == null && dev.avUrl == null) return;
        executor.execute(() -> {
            try {
                String body =
                    "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
                    "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
                    "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
                    "<s:Body>" +
                    "<u:SendKey xmlns:u=\"urn:schemas-upnp-org:service:RemoteControl:1\">" +
                    "<InstanceID>0</InstanceID><Name>" + key + "</Name>" +
                    "</u:SendKey>" +
                    "</s:Body></s:Envelope>";
                String target = dev.rcUrl != null ? dev.rcUrl : dev.avUrl;
                httpPost(target, "urn:schemas-upnp-org:service:RemoteControl:1#SendKey", body);
            } catch (Exception e) {
                Log.w(TAG, "Taste " + key + " konnte nicht gesendet werden", e);
            }
        });
    }

    public void setVolume(TvDevice dev, final int vol) {
        if (dev.rcUrl == null) return;
        executor.execute(() -> {
            try {
                String body =
                    "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
                    "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
                    "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
                    "<s:Body>" +
                    "<u:SetVolume xmlns:u=\"urn:schemas-upnp-org:service:RenderingControl:1\">" +
                    "<InstanceID>0</InstanceID><Channel>Master</Channel>" +
                    "<DesiredVolume>" + vol + "</DesiredVolume>" +
                    "</u:SetVolume>" +
                    "</s:Body></s:Envelope>";
                httpPost(dev.rcUrl, "urn:schemas-upnp-org:service:RenderingControl:1#SetVolume", body);
            } catch (Exception e) {
                Log.w(TAG, "SetVolume fehlgeschlagen", e);
            }
        });
    }

    public void powerToggle(TvDevice dev) {
        if (dev.avUrl == null) { sendKey(dev, "Power"); return; }
        executor.execute(() -> {
            try {
                String body =
                    "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
                    "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
                    "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
                    "<s:Body>" +
                    "<u:SetPower xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">" +
                    "<InstanceID>0</InstanceID><PowerState>TurningOff</PowerState>" +
                    "</u:SetPower>" +
                    "</s:Body></s:Envelope>";
                httpPost(dev.avUrl, "urn:schemas-upnp-org:service:AVTransport:1#SetPower", body);
            } catch (Exception e) {
                sendKey(dev, "Power"); // Fallback auf RC:SendKey
            }
        });
    }

    // ---------- HTTP-Helfer ----------

    private static String between(String s, String a, String b) {
        int i = s.indexOf(a); if (i < 0) return null;
        int j = s.indexOf(b, i + a.length()); if (j < 0) return null;
        return s.substring(i + a.length(), j).trim();
    }

    private static String httpGet(String url) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                new java.net.URL(url).openConnection();
        c.setConnectTimeout(2500);
        c.setReadTimeout(2500);
        BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = r.readLine()) != null) sb.append(line);
        r.close();
        return sb.toString();
    }

    private static void httpPost(String url, String soapAction, String body) throws Exception {
        Socket s = openSocket(url, 3000);
        try {
            java.net.URL u = new java.net.URL(url);
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            String req =
                "POST " + (u.getPath().isEmpty() ? "/" : u.getPath()) + " HTTP/1.1\r\n" +
                "Host: " + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : "") + "\r\n" +
                "Content-Type: text/xml; charset=\"utf-8\"\r\n" +
                "SOAPAction: \"" + soapAction + "\"\r\n" +
                "Content-Length: " + payload.length + "\r\n" +
                "Connection: close\r\n\r\n";
            OutputStream os = s.getOutputStream();
            os.write(req.getBytes(StandardCharsets.UTF_8));
            os.write(payload);
            os.flush();
            s.setSoTimeout(3000);
            // Antwort lesen (bis Server schließt)
            BufferedReader br = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String l; int n = 0;
            while ((l = br.readLine()) != null && n++ < 50) sb.append(l).append('\n');
            Log.d(TAG, "SOAP-Antwort: " + sb);
        } finally {
            s.close();
        }
    }

    /**
     * Öffnet einen Socket; nutzt bei Bedarf die Handy-WLAN-IP als Quell-Adresse,
     * falls mehrere Netzwerke (Mobile Daten + WLAN) aktiv sind.
     */
    private static Socket openSocket(String url, int timeoutMs) throws Exception {
        java.net.URL u = new java.net.URL(url);
        InetAddress host = InetAddress.getByName(u.getHost());
        int port = u.getPort() > 0 ? u.getPort() : 80;
        Socket sock = new Socket();
        InetAddress local = pickLocalAddrFor(host);
        if (local != null) {
            sock.bind(new java.net.InetSocketAddress(local, 0));
        }
        sock.connect(new java.net.InetSocketAddress(host, port), timeoutMs);
        return sock;
    }

    private static InetAddress pickLocalAddrFor(InetAddress target) {
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            while (ifs.hasMoreElements()) {
                NetworkInterface ni = ifs.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    if (ia.getAddress() instanceof java.net.Inet4Address &&
                        target instanceof java.net.Inet4Address) {
                        byte[] a = ia.getAddress().getAddress();
                        byte[] t = target.getAddress();
                        // gleiches /24-Subnetz bevorzugen
                        if (a[0] == t[0] && a[1] == t[1] && a[2] == t[2]) return ia.getAddress();
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
    }
}
