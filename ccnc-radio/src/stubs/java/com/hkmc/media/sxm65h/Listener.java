package com.hkmc.media.sxm65h;
/** Compile-time stub (NOT packaged). Only the callbacks ccNC overrides. */
public class Listener {
    public Listener() {}
    public void onAlbumArtsReceived(int channelId, ChannelArt[] arts) {}
    public void onAllAvailableCategoriesReceived(Category[] categories, int result) {}
    public void onAllAvailableChannelsReceived(Channel[] channels, int result) {}
    public void onAllAvailableChannelsImgReceived(Channel[] channels, int result) {}
    public void onUpdatedChannelsReceived(Channel[] channels) {}
    public void onRemovedChannelsReceived(Channel[] channels) {}
    public void onAntennaStateChanged(int antennaNumber, int state) {}
    public void onCategoryNameReceived(int categoryId, String shortName, String longName) {}
    public void onChannelArtsReceived(int channelId, ChannelArt[] arts) {}
    public void onChannelNameReceived(int channelId, int serviceId, String shortName, String longName) {}
    public void onContentDescriptionReceived(ContentDescription cd) {}
    public void onCurrentChannelUpdated(Channel channel) {}
    public void onModuleStateChanged(int state, int errorCode) {}
    public void onSignalQualityChanged(int state, int composite, int satellite, int terrestrial) {}
    public void onStateChanged(State state) {}
    public void onSubscriptionChanged(int status, int reasonCode, long utcTime, String reason, String phoneNumber, int state,
            String shortMsg, String shortPhone, String longMsg, String longPhone, int opMode) {}
    public void onServiceDied() {}
}
