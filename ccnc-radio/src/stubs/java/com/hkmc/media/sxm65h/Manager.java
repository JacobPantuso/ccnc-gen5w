package com.hkmc.media.sxm65h;
import android.content.Context;
/** Compile-time stub of the unit's framework class (NOT packaged; the car's automotive.jar provides it). */
public class Manager {
    public Manager(Context c) {}
    public void addListener(Listener l) {}
    public void removeListener(Listener l) {}
    public void requestAllAvailableChannels() {}
    public void requestAllAvailableCategories() {}
    public void requestAllAvailableChannelsImg() {}
    public int getLastTunedChannelID() { return 0; }
    public int tuneDirect(int channelId, boolean override) { return 0; }
    public int requestContentDescription(int channelId) { return 0; }
    public int requestChannelArt(int channelId) { return 0; }
    public String requestAlbumArt(int channelId) { return ""; }
    public int isChannelSubscribed(int channelId) { return 0; }
}
