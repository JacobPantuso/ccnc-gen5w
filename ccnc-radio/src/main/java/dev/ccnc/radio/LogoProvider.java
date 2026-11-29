package dev.ccnc.radio;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Station logos for the other ccNC screens (the now-playing chip, ccNC Home's Quick Control and popup):
 * content://dev.ccnc.radio.logo/<kind>_<units>.png, read-only, from the logos ccNC Radio keeps (StationArt,
 * files/art). Kinds as Radio.KIND_*: 1 AM (units kHz), 2 FM (units 0.01 MHz), 3 SiriusXM (units = channel).
 * Only a logo ccNC Radio has received at least once (HD Radio stations) is there; anything else is "not found".
 */
public final class LogoProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (name == null || !name.matches("[0-9]_[0-9]{1,6}\\.png")) throw new FileNotFoundException(String.valueOf(uri));
        File f = new File(new File(getContext().getFilesDir(), "art"), name);
        if (!f.isFile()) throw new FileNotFoundException(name);
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public String getType(Uri uri) { return "image/png"; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
