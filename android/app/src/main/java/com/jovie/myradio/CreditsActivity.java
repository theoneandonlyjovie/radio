package com.jovie.myradio;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Opened from the widgets: shows credits for the song playing now, over whatever is on screen. */
public class CreditsActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String title = Store.songTitle(this), artist = Store.songArtist(this);
        if (title.isEmpty() && artist.isEmpty()) {
            // Nothing playing with song info: open the app instead.
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
            return;
        }
        Credits.show(this, artist, title, this::finish);
    }
}
