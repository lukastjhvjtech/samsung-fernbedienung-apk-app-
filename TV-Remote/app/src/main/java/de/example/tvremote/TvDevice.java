package de.example.tvremote;

/** Ein im WLAN gefundener TV (UPnP MediaRenderer). */
public class TvDevice {
    public final String name;
    public final String rcUrl;   // RenderingControl / RemoteControl Steuer-URL
    public final String avUrl;   // AVTransport Steuer-URL (kann null sein)

    public TvDevice(String name, String rcUrl, String avUrl) {
        this.name = name;
        this.rcUrl = rcUrl;
        this.avUrl = avUrl;
    }

    @Override
    public String toString() { return name; }
}
