package app.nazzel.android;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.TileService;

/**
 * One tile in the quick settings shade, for the moment a link is in his clipboard
 * and the app is nowhere near the screen he is on.
 *
 * A tile cannot read the clipboard, because Android gives the clipboard only to
 * the app with focus. So the tile opens Nazzel with the intent to paste and go,
 * the same contract the home-screen widget uses.
 */
public class NazzelTile extends TileService {

    @Override
    public void onClick() {
        Intent intent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(NazzelWidget.EXTRA_AUTO_PASTE, true);
        PendingIntent pending = PendingIntent.getActivity(this, 21, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(pending);
        } else {
            startActivityAndCollapse(intent);
        }
    }
}
