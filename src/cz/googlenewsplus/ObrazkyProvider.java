package cz.googlenewsplus;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileNotFoundException;

/** Vydává domovské obrazovce uložené obrázky ke zprávám. Jen ke čtení a jen soubory z jedné složky. */
public final class ObrazkyProvider extends ContentProvider {
    @Override
    public ParcelFileDescriptor openFile(Uri uri, String rezim) throws FileNotFoundException {
        String jmeno = uri.getLastPathSegment();
        if (!"r".equals(rezim) || jmeno == null || !jmeno.matches("[0-9a-f]{32}\\.jpg")) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(new File(Uloziste.slozkaObrazku(getContext()), jmeno), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return "image/jpeg";
    }

    @Override
    public Cursor query(Uri uri, String[] sloupce, String vyber, String[] argumenty, String razeni) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues hodnoty) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String vyber, String[] argumenty) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues hodnoty, String vyber, String[] argumenty) {
        throw new UnsupportedOperationException();
    }
}
