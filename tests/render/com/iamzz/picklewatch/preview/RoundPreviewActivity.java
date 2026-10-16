package com.iamzz.picklewatch.preview;

import android.app.Activity;
import android.os.Bundle;
import android.content.res.Configuration;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import com.iamzz.picklewatch.RoundScreenView;
import com.iamzz.picklewatch.core.RoundPreviewData;
import com.iamzz.picklewatch.core.RoundScreen.Scene;
import java.util.List;
import java.io.File;
import java.io.FileOutputStream;

/** Standalone TEST application. Same production Android renderer and Paint.
 * Never loads MainActivity/SessionStore/sensors/BLE. No production hooks. */
public final class RoundPreviewActivity extends Activity {
    private List<Scene> scenes;
    private RoundScreenView view;
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().getDecorView().setSystemUiVisibility(5894);
        Configuration config = new Configuration(getResources().getConfiguration());
        config.fontScale = getIntent().getFloatExtra("fontScale", config.fontScale);
        Context context = createConfigurationContext(config);
        float density = context.getResources().getDisplayMetrics().density;
        double size = getIntent().getIntExtra("viewportDp", Math.round(getResources().getDisplayMetrics().widthPixels / density));
        scenes = RoundPreviewData.scenes(size, getIntent().getBooleanExtra("stress", false));
        view = new RoundScreenView(context);
        view.setListener(new RoundScreenView.Listener() {
            @Override public void action(String id, boolean longPress) {
                // This only demonstrates gesture callbacks, never saves a fixture.
                view.message("预览回调：" + id + (longPress ? " · 长按" : ""), false);
            }
            @Override public void page(int page) {
                for (Scene s : scenes) if (s.name.equals(page == 1 ? "controls" : "active")) { view.setScene(s); break; }
            }
            @Override public void holdCancelled() { view.message("请按住至边框进度完成", false); }
        });
        int requested = getIntent().getIntExtra("page", -1);
        if (requested >= 0) show(Math.min(requested, scenes.size() - 1)); else menu();
    }
    private void menu() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < scenes.size(); i++) {
            final int index = i;
            Button b = new Button(this); b.setAllCaps(false); b.setText(i + " " + scenes.get(i).name);
            b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { show(index); } });
            list.addView(b);
        }
        scroll.addView(list); setContentView(scroll);
    }
    private void show(final int index) {
        if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(0xff000000);
        int vp = getIntent().getIntExtra("viewportDp", 0);
        int px = vp == 0 ? -1 : Math.round(vp * view.getResources().getDisplayMetrics().density);
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(px, px, Gravity.CENTER);
        root.addView(view, lp); view.setScene(scenes.get(index)); setContentView(root);
        final int row = getIntent().getIntExtra("row", -1);
        view.post(new Runnable() { @Override public void run() {
            if (row >= 0) view.scrollToRow(row);
            if (getIntent().getBooleanExtra("export", false)) export(index);
        }});
    }
    private void export(int index) {
        if (view.getWidth() == 0 || view.getHeight() == 0) return;
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        File target = new File(getExternalFilesDir(null), "android-page-" + index + ".png");
        try (FileOutputStream output = new FileOutputStream(target)) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, output); }
        catch (java.io.IOException e) { throw new RuntimeException(e); }
        finally { bitmap.recycle(); }
    }
    @Override public void onBackPressed() { menu(); }
}
