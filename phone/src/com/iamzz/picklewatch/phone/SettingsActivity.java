package com.iamzz.picklewatch.phone;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.iamzz.picklewatch.phone.core.SessionRepository;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Phone-owned body-weight and WebDAV backup settings. */
public final class SettingsActivity extends Activity {
    private static final int COLOR_BACKGROUND = PhoneUi.COLOR_BACKGROUND;
    private static final int COLOR_SURFACE = PhoneUi.COLOR_SURFACE;
    private static final int COLOR_TEXT = PhoneUi.COLOR_TEXT;
    private static final int COLOR_MUTED = PhoneUi.COLOR_MUTED;
    private static final int COLOR_GREEN = PhoneUi.COLOR_GREEN;
    private static final int COLOR_ON_ACCENT = PhoneUi.COLOR_ON_ACCENT;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private int selectedWeight;
    private TextView weightValue;
    private TextView operationStatus;
    private TextView bindingStatus;
    private EditText urlInput, userInput, passwordInput;
    private Button backupButton, restoreButton;
    private boolean passwordVisible;
    private boolean destroyed;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        PhoneUi.prepareWindow(this);
        selectedWeight = PhoneSettingsStore.weight(this);
        render();
    }

    @Override protected void onStart() {
        super.onStart();
        ReceiverService.activityStarted(this);
    }

    @Override protected void onDestroy() {
        destroyed = true; executor.shutdownNow(); mainHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void render() {
        LinearLayout content = verticalContent();
        TextView title = text("设置", 24, COLOR_TEXT, Gravity.START);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(title, fullWidthMargins(0, 0, 0, 8));

        LinearLayout weightCard = sectionCard();
        TextView weightTitle = text("体重", 18, COLOR_TEXT, Gravity.START);
        weightTitle.setTypeface(Typeface.DEFAULT_BOLD);
        weightCard.addView(weightTitle, fullWidthMargins(0, 0, 0, 5));
        LinearLayout weightRow = new LinearLayout(this);
        weightRow.setOrientation(LinearLayout.HORIZONTAL); weightRow.setGravity(Gravity.CENTER_VERTICAL);
        Button minus = button("－", COLOR_SURFACE, COLOR_GREEN);
        Button plus = button("＋", COLOR_SURFACE, COLOR_GREEN);
        weightValue = text(selectedWeight + " kg", 22, COLOR_TEXT, Gravity.CENTER);
        weightValue.setTypeface(Typeface.DEFAULT_BOLD);
        weightValue.setBackground(rounded(COLOR_SURFACE, 16, Color.rgb(48, 60, 42), 1));
        minus.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            selectedWeight = Math.max(PhoneSettingsStore.MIN_WEIGHT_KG, selectedWeight - 1); updateWeight(); }});
        plus.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            selectedWeight = Math.min(PhoneSettingsStore.MAX_WEIGHT_KG, selectedWeight + 1); updateWeight(); }});
        weightRow.addView(minus, new LinearLayout.LayoutParams(dp(64), dp(52)));
        LinearLayout.LayoutParams valueParams = weighted(1f); valueParams.height = dp(52); valueParams.setMargins(dp(8),0,dp(8),0);
        weightRow.addView(weightValue, valueParams); weightRow.addView(plus, new LinearLayout.LayoutParams(dp(64), dp(52)));
        weightCard.addView(weightRow, fullWidthMargins(0, 0, 0, 10));
        Button saveWeight = button("保存体重", COLOR_GREEN, COLOR_ON_ACCENT);
        saveWeight.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            PhoneSettingsStore.saveWeight(SettingsActivity.this, selectedWeight, System.currentTimeMillis());
            Toast.makeText(SettingsActivity.this,
                    "已保存", Toast.LENGTH_SHORT).show();
        }});
        weightCard.addView(saveWeight, fullWidthMargins(0, 0, 0, 0));
        content.addView(weightCard, fullWidthMargins(0, 0, 0, 16));

        LinearLayout bindingCard = sectionCard();
        TextView bindingTitle = text("系统蓝牙配对", 18, COLOR_TEXT, Gravity.START);
        bindingTitle.setTypeface(Typeface.DEFAULT_BOLD);
        bindingCard.addView(bindingTitle, fullWidthMargins(0, 0, 0, 5));
        bindingStatus = text(bindingStatusText(), 13, COLOR_MUTED, Gravity.START);
        bindingCard.addView(bindingStatus, fullWidthMargins(0, 0, 0, 10));
        content.addView(bindingCard, fullWidthMargins(0, 0, 0, 16));

        LinearLayout davCard = sectionCard();
        TextView davTitle = text("WebDAV 备份", 18, COLOR_TEXT, Gravity.START);
        davTitle.setTypeface(Typeface.DEFAULT_BOLD); davCard.addView(davTitle, fullWidthMargins(0, 0, 0, 5));
        urlInput = input("WebDAV 目录或备份文件地址", PhoneSettingsStore.webDavUrl(this), false);
        userInput = input("用户名", PhoneSettingsStore.webDavUser(this), false);
        passwordInput = input("密码 / 应用密码", PhoneSettingsStore.webDavPassword(this), true);
        configurePasswordToggle();
        davCard.addView(urlInput, fullWidthMargins(0, 0, 0, 8));
        davCard.addView(userInput, fullWidthMargins(0, 0, 0, 8));
        davCard.addView(passwordInput, fullWidthMargins(0, 0, 0, 10));
        Button saveDav = button("保存 WebDAV 设置", COLOR_SURFACE, COLOR_GREEN);
        saveDav.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { saveWebDav();
            Toast.makeText(SettingsActivity.this, "已保存", Toast.LENGTH_SHORT).show(); }});
        davCard.addView(saveDav, fullWidthMargins(0, 0, 0, 10));
        LinearLayout davActions = new LinearLayout(this); davActions.setOrientation(LinearLayout.HORIZONTAL);
        backupButton = button("立即备份", COLOR_GREEN, COLOR_ON_ACCENT);
        restoreButton = button("从备份恢复", COLOR_SURFACE, COLOR_GREEN);
        backupButton.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { runBackup(); }});
        restoreButton.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { confirmRestore(); }});
        davActions.addView(backupButton, weighted(1f)); LinearLayout.LayoutParams restoreParams=weighted(1f); restoreParams.setMargins(dp(8),0,0,0);
        davActions.addView(restoreButton, restoreParams); davCard.addView(davActions, fullWidthMargins(0,0,0,10));
        operationStatus = text("", 13, COLOR_MUTED, Gravity.START);
        davCard.addView(operationStatus, fullWidthMargins(0,0,0,0));
        content.addView(davCard, fullWidthMargins(0,0,0,18));
        content.addView(text("版本 v" + versionName(), 12, COLOR_MUTED, Gravity.CENTER), fullWidthMargins(0,8,0,8));
        setScrollable(content);
    }

    private void updateWeight() { weightValue.setText(selectedWeight + " kg"); }

    private String bindingStatusText() {
        return "在系统蓝牙设置中配对手表";
    }

    private void saveWebDav() {
        PhoneSettingsStore.saveWebDav(this, urlInput.getText().toString(),
                userInput.getText().toString(), passwordInput.getText().toString());
    }

    private void runBackup() {
        saveWebDav(); operationStatus.setText("正在上传备份…"); setOperationRunning(true);
        final String url=urlInput.getText().toString(), user=userInput.getText().toString(), password=passwordInput.getText().toString();
        executor.execute(new Runnable() { @Override public void run() {
            final WebDavBackupManager.Result result = WebDavBackupManager.backup(SettingsActivity.this,
                    new SessionRepository(getFilesDir()), url, user, password);
            postResult(result);
        }});
    }

    private void confirmRestore() {
        saveWebDav();
        new AlertDialog.Builder(this).setTitle("从 WebDAV 恢复？")
                .setMessage("恢复会合并远端记录，不覆盖同名但内容不同的本地记录。")
                .setNegativeButton("取消", null)
                .setPositiveButton("恢复", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { runRestore(); }
                }).show();
    }

    private void runRestore() {
        operationStatus.setText("正在下载并校验备份…"); setOperationRunning(true);
        final String url=urlInput.getText().toString(), user=userInput.getText().toString(), password=passwordInput.getText().toString();
        executor.execute(new Runnable() { @Override public void run() {
            final WebDavBackupManager.Result result = WebDavBackupManager.restore(SettingsActivity.this,
                    new SessionRepository(getFilesDir()), url, user, password);
            mainHandler.post(new Runnable() { @Override public void run() {
                if (destroyed) return; selectedWeight = PhoneSettingsStore.weight(SettingsActivity.this);
                updateWeight(); postResultNow(result);
                if (result.success) sendBroadcast(new android.content.Intent(ReceiverService.ACTION_SESSIONS_CHANGED).setPackage(getPackageName()));
            }});
        }});
    }

    private void postResult(final WebDavBackupManager.Result result) {
        mainHandler.post(new Runnable() { @Override public void run() { if (!destroyed) postResultNow(result); }});
    }
    private void postResultNow(WebDavBackupManager.Result result) {
        setOperationRunning(false); operationStatus.setText(result.message);
        Toast.makeText(this, result.message, Toast.LENGTH_LONG).show();
    }

    private EditText input(String hint, String value, boolean password) {
        EditText input = new EditText(this); input.setHint(hint); input.setText(value); input.setTextSize(15);
        input.setTextColor(COLOR_TEXT); input.setHintTextColor(COLOR_MUTED); input.setSingleLine(true);
        input.setMinHeight(dp(52)); input.setPadding(dp(14),0,dp(14),0);
        input.setBackground(rounded(PhoneUi.COLOR_SURFACE_RAISED,14,PhoneUi.COLOR_BORDER,1));
        if (password) input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return input;
    }

    private void configurePasswordToggle() {
        updatePasswordIcon();
        passwordInput.setContentDescription("WebDAV 应用密码，点右侧图标显示密码");
        passwordInput.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, MotionEvent event) {
                boolean iconArea = event.getX() >= view.getWidth() - dp(52);
                if (!iconArea) return false;
                if (event.getAction() == MotionEvent.ACTION_DOWN) return true;
                if (event.getAction() == MotionEvent.ACTION_UP) {
                    passwordVisible = !passwordVisible;
                    passwordInput.setTransformationMethod(passwordVisible
                            ? null : PasswordTransformationMethod.getInstance());
                    passwordInput.setSelection(passwordInput.getText().length());
                    passwordInput.setContentDescription("WebDAV 应用密码，点右侧图标"
                            + (passwordVisible ? "隐藏" : "显示") + "密码");
                    updatePasswordIcon();
                    return true;
                }
                return false;
            }
        });
    }

    private void updatePasswordIcon() {
        passwordInput.setCompoundDrawablesWithIntrinsicBounds(
                null, null, new PasswordEyeDrawable(
                        COLOR_GREEN, dp(24), passwordVisible), null);
        passwordInput.setCompoundDrawablePadding(dp(12));
    }

    private void setOperationRunning(boolean running) {
        if (backupButton != null) backupButton.setEnabled(!running);
        if (restoreButton != null) restoreButton.setEnabled(!running);
    }

    private LinearLayout sectionCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(rounded(COLOR_SURFACE, 18, PhoneUi.COLOR_BORDER, 1));
        return card;
    }

    private String versionName() { try { return getPackageManager().getPackageInfo(getPackageName(),0).versionName; }
        catch (Exception ignored) { return "--"; } }
    private LinearLayout verticalContent() { LinearLayout v=new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding(dp(18),dp(10),dp(18),dp(26)); v.setBackgroundColor(COLOR_BACKGROUND); return v; }
    private void setScrollable(LinearLayout content) {
        PhoneUi.setScrollableContent(this, content, PhoneUi.TAB_SETTINGS);
    }
    private TextView text(String value,float size,int color,int gravity) { TextView v=new TextView(this); v.setText(value); v.setTextSize(size);
        v.setTextColor(color); v.setGravity(gravity); v.setIncludeFontPadding(false); return v; }
    private Button button(String label,int background,int foreground) { Button b=new Button(this); b.setText(label); b.setTextColor(foreground);
        b.setTextSize(15); b.setAllCaps(false); b.setMinHeight(dp(52));
        b.setTypeface(Typeface.DEFAULT_BOLD); b.setPadding(dp(12),dp(7),dp(12),dp(7));
        b.setBackground(rounded(background,14,background==COLOR_SURFACE?PhoneUi.COLOR_BORDER:0,
                background==COLOR_SURFACE?1:0)); return b; }
    private GradientDrawable rounded(int color,int radius,int strokeColor,int stroke) { GradientDrawable d=new GradientDrawable(); d.setColor(color);
        d.setCornerRadius(dp(radius)); if(stroke>0)d.setStroke(dp(stroke),strokeColor); return d; }
    private LinearLayout.LayoutParams fullWidthMargins(int l,int t,int r,int b) { LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT); p.setMargins(dp(l),dp(t),dp(r),dp(b)); return p; }
    private LinearLayout.LayoutParams weighted(float weight) { return new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,weight); }
    private int dp(int v) { return Math.round(v*getResources().getDisplayMetrics().density); }

    private static final class PasswordEyeDrawable extends Drawable {
        private final int size;
        private final boolean passwordVisible;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        PasswordEyeDrawable(int color, int size, boolean passwordVisible) {
            this.size = size;
            this.passwordVisible = passwordVisible;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            setBounds(0, 0, size, size);
        }

        @Override public void draw(Canvas canvas) {
            float width = getBounds().width();
            float height = getBounds().height();
            float scale = Math.min(width, height) / 24f;
            float left = getBounds().left + (width - 24f * scale) / 2f;
            float top = getBounds().top + (height - 24f * scale) / 2f;
            int checkpoint = canvas.save();
            canvas.translate(left, top);
            canvas.scale(scale, scale);
            paint.setStrokeWidth(2f);
            canvas.drawOval(new RectF(3f, 6f, 21f, 18f), paint);
            canvas.drawCircle(12f, 12f, 3f, paint);
            if (passwordVisible) canvas.drawLine(5f, 4f, 19f, 20f, paint);
            canvas.restoreToCount(checkpoint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) {
            paint.setColorFilter(filter); invalidateSelf();
        }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
    }
}
