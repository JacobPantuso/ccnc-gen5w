package dev.ccnc.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import dev.ccnc.common.Notice;
import dev.ccnc.common.ThemePacks;

/**
 * A theme package's install script (root) tells Home it's done: "pack" = the theme's id. Exported, so anyone can send it:
 * it only ever names a theme that is really installed.
 */
public final class ThemeInstalledReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        ThemePacks.Pack p = ThemePacks.find(c, i.getStringExtra("pack"));
        if (p != null && !ThemePacks.USER_FONT.equals(p.id)) Notice.show(c, dev.ccnc.common.Lang.f("{} is installed. Choose it in Screen Theme.", dev.ccnc.common.Lang.asIs(ThemeVideo.desc(p.name, p.id))));
    }
}
