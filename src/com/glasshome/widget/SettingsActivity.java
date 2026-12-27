package com.glasshome.widget;

import android.app.Activity;
import android.app.WallpaperManager;
import android.content.Intent;
import android.graphics.*;
import android.os.Bundle;
import android.widget.*;
import java.io.FileOutputStream;

public class SettingsActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(48, 48, 48, 48);
        Button pick = new Button(this);
        pick.setText("Choose wallpaper");
        pick.setOnClickListener(v -> startActivityForResult(
                new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), 1));
        list.addView(pick);
        slider(list, "Blur", "blur", 3, 12);
        slider(list, "Corner radius", "radius", 32, 60);
        slider(list, "Refraction width", "band", 18, 48);
        slider(list, "Refraction strength", "bend", 28, 60);
        slider(list, "Rainbow edge", "disperse", 0, 30);
        slider(list, "White tint", "tint", 8, 50);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(list);
        setContentView(scroll);
    }

    private void slider(LinearLayout list, String title, String key, int def, int max) {
        TextView label = new TextView(this);
        label.setText(title);
        label.setPadding(0, 32, 0, 0);
        SeekBar bar = new SeekBar(this);
        bar.setMax(max);
        bar.setProgress(Glass.prefs(this).getInt(key, def));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean user) {
                if (!key.equals("blur")) Glass.prefs(SettingsActivity.this).edit().putInt(key, v).apply();
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {
                if (key.equals("blur")) {
                    Glass.prefs(SettingsActivity.this).edit().putInt(key, s.getProgress()).apply();
                    work(null);
                }
            }
        });
        list.addView(label);
        list.addView(bar);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (res == RESULT_OK && data != null) work(data.getData());
    }

    private void work(android.net.Uri uri) {
        Rect screen = getWindowManager().getMaximumWindowMetrics().getBounds();
        new Thread(() -> {
            try {
                if (uri != null) {
                    Bitmap in = ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), uri),
                            (d, i, s) -> {
                                d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                                float k = Math.max(screen.width() / (float) i.getSize().getWidth(),
                                        screen.height() / (float) i.getSize().getHeight());
                                d.setTargetSize((int) Math.ceil(i.getSize().getWidth() * k),
                                        (int) Math.ceil(i.getSize().getHeight() * k));
                            });
                    Bitmap crop = Bitmap.createBitmap(in, (in.getWidth() - screen.width()) / 2,
                            (in.getHeight() - screen.height()) / 2, screen.width(), screen.height());
                    try (FileOutputStream out = new FileOutputStream(Glass.source(this))) {
                        crop.compress(Bitmap.CompressFormat.PNG, 100, out);
                    }
                    WallpaperManager wm = WallpaperManager.getInstance(this);
                    wm.suggestDesiredDimensions(screen.width(), screen.height());
                    wm.setBitmap(crop);
                }
                Glass.rebuild(this, Glass.prefs(this).getInt("blur", 3));
                runOnUiThread(() -> {
                    Glass.prefs(this).edit().putLong("version", System.currentTimeMillis()).apply();
                    Toast.makeText(this, "Glass updated", Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Failed: " + e, Toast.LENGTH_LONG).show());
            }
        }).start();
    }
}
