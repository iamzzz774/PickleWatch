package com.iamzz.picklewatch.phone;

import android.app.Activity;
import android.net.Uri;
import java.io.*;
import com.iamzz.picklewatch.phone.core.LocalArchive;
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

    private Button healthToggle, healthRetry;
    private TextView healthStatus;
    private static final int HEALTH_REQUEST = 734;

    private void refreshHealth() {
        if (healthToggle == null) return;
        boolean available = HealthExport.supported(this);
        boolean on = HealthExport.enabled(this);
        boolean granted = HealthExport.granted(this, HealthExport.EXERCISE);
        healthToggle.setEnabled(available || on);
        healthToggle.setText(on ? "关闭自动写入" : "授权并补传历史及新记录");
        healthRetry.setVisibility(on && available ? View.VISIBLE : View.GONE);
        healthRetry.setText(granted ? "重试待写记录" : "重新授权");
        healthStatus.setText(!available ? "需要 Android 14 及可用的健康互联服务" : !on ? "已关闭"
                : (!granted ? "已暂停：缺少运动权限" : HealthExport.granted(this, HealthExport.ENERGY)
                    ? "已开启 · 含估算总热量" : "已开启 · 不含热量") + HealthExport.status(this));
    }
    private void requestHealth() {
        try {
            requestPermissions(new String[]{HealthExport.EXERCISE, HealthExport.ENERGY}, HEALTH_REQUEST);
        } catch (RuntimeException unavailable) { healthStatus.setText("无法请求权限，请检查系统健康互联设置"); }
    }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != HEALTH_REQUEST) return;
        if (HealthExport.granted(this, HealthExport.EXERCISE)) {
            HealthExport.enable(this, true);
            HealthExport.retry(this);
            refreshHealth();
        } else healthStatus.setText("未获运动写入权限，请在系统健康互联中授权");
    }
    @Override protected void onResume() { super.onResume(); HealthExport.retry(this); refreshHealth(); }

    private static final int SAVE_ZIP = 735, LOAD_ZIP = 736;
    private Button saveZip, loadZip, shareZip;
    private TextView localStatus;

    private void chooseZip(boolean save) {
        Intent picker = new Intent(save ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        picker.setType(save ? "application/zip" : "*/*");
        if (save) picker.putExtra(Intent.EXTRA_TITLE, "PickleWatch-" +
                new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(new java.util.Date()) + ".zip");
        try { startActivityForResult(picker, save ? SAVE_ZIP : LOAD_ZIP); }
        catch (RuntimeException unavailable) { localStatus.setText("无法打开系统文件选择器"); }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if ((request != SAVE_ZIP && request != LOAD_ZIP) || result != RESULT_OK || data == null) return;
        final Uri uri = data.getData();
        if (uri == null || !"content".equals(uri.getScheme())) { localStatus.setText("请选择系统文件中的 ZIP"); return; }
        if (request == SAVE_ZIP) { runZip(uri, true); return; }
        new AlertDialog.Builder(this).setTitle("导入运动记录？")
                .setMessage("只添加缺少的记录，同 ID 保留手机上的数据和比分。不更改设置。请仅导入自己的 PickleWatch 备份。")
                .setNegativeButton("取消", null)
                .setPositiveButton("合并导入", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) { runZip(uri, false); }
                }).show();
    }

    private void runZip(final Uri uri, final boolean save) {
        saveZip.setEnabled(false); loadZip.setEnabled(false); shareZip.setEnabled(false);
        localStatus.setText(save ? "正在打包全部记录…" : "正在校验并合并记录…");
        executor.execute(new Runnable() {
            public void run() {
                final String message = transferZip(uri, save);
                mainHandler.post(new Runnable() {
                    public void run() {
                        if (destroyed) return;
                        saveZip.setEnabled(true); loadZip.setEnabled(true); shareZip.setEnabled(true);
                        localStatus.setText(message);
                        Toast.makeText(SettingsActivity.this, message, Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    private void shareArchive(final File archive) {
        mainHandler.post(new Runnable() {
            public void run() {
                if (destroyed || isFinishing()) return;
                Uri source = new Uri.Builder().scheme("content").authority(TcxExportProvider.AUTHORITY)
                        .appendPath("zip").appendPath(archive.getName()).build();
                Intent send = new Intent(Intent.ACTION_SEND).setType("application/zip");
                send.putExtra(Intent.EXTRA_STREAM, source);
                send.setClipData(android.content.ClipData.newRawUri("PickleWatch", source));
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try { startActivity(Intent.createChooser(send, "分享运动记录")); }
                catch (RuntimeException unavailable) {
                    Toast.makeText(SettingsActivity.this, "未能打开分享面板，请使用导出全部记录", Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private String transferZip(Uri uri, boolean save) {
        File temp = null;
        String stage = "创建临时文件";
        try {
            temp = File.createTempFile("local-records-", ".zip", getCacheDir());
            SessionRepository repo = new SessionRepository(getFilesDir());
            if (save) {
                stage = "读取记录或校验 ZIP";
                LocalArchive.Result result = LocalArchive.export(temp, repo, System.currentTimeMillis());
                String skipped = result.skipped == 0 ? "" : "，跳过 " + result.skipped + " 条无法读取的记录（原文件保留）";
                if (result.count == 0) return "无可导出记录" + skipped;
                if (uri == null) {
                    stage = "准备分享";
                    File dir = new File(getCacheDir(), "zip_exports");
                    if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException();
                    File[] old = dir.listFiles();
                    if (old != null) for (File f : old) {
                        if (f.getName().matches("PickleWatch-[0-9a-f-]{36}[.]zip")
                                && f.lastModified() < System.currentTimeMillis() - 86400000L) f.delete();
                    }
                    File archive = new File(dir, "PickleWatch-" + java.util.UUID.randomUUID() + ".zip");
                    if (!temp.renameTo(archive)) throw new IOException();
                    shareArchive(archive);
                    return "已打包 " + result.count + " 条" + skipped + "。含个人运动数据，请谨慎分享。";
                }
                stage = "打开保存位置";
                try (InputStream in = new FileInputStream(temp);
                     OutputStream out = getContentResolver().openOutputStream(uri, "w")) {
                    if (out == null) throw new IOException();
                    stage = "写入目标文件";
                    LocalArchive.transfer(in, out);
                }
                return "已导出 " + result.count + " 条" + skipped;
            }
            stage = "读取备份";
            try (InputStream in = getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(temp)) {
                LocalArchive.transfer(in, out);
            }
            stage = "校验或合并备份";
            return LocalArchive.merge(temp, repo, System.currentTimeMillis());
        } catch (Exception error) {
            return stage + "失败（" + error.getClass().getSimpleName() + "）"
                    + (save && uri != null ? "。请改用直接分享，勿使用未完成的文件。" : "");
        } finally { if (temp != null) temp.delete(); }
    }

    private void render() {
        LinearLayout content = verticalContent();
        TextView title = text("设置", 20, COLOR_TEXT, Gravity.START);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(title, fullWidthMargins(0, 0, 0, 8));

        LinearLayout local = sectionCard();
        local.addView(PhoneUi.section(this,"本地数据 · ZIP"));
        localStatus = text("导出手机全部运动记录和修改后的比分。ZIP 含心率等个人数据，请谨慎分享。", 13, COLOR_MUTED, Gravity.START);
        local.addView(localStatus, fullWidthMargins(0,8,0,12));
        saveZip = button("导出全部", COLOR_GREEN, COLOR_ON_ACCENT);
        loadZip = button("导入", COLOR_SURFACE, COLOR_GREEN);
        saveZip.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { chooseZip(true); }
        });
        loadZip.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { chooseZip(false); }
        });
        shareZip = button("分享", COLOR_SURFACE, COLOR_GREEN);
        shareZip.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { runZip(null, true); }
        });
        LinearLayout files = new LinearLayout(this);
        files.addView(saveZip,weighted(1.35f));
        LinearLayout.LayoutParams gap = weighted(1f);
        gap.setMargins(dp(7),0,dp(7),0);
        files.addView(loadZip,gap);
        files.addView(shareZip,weighted(1f));
        saveZip.setContentDescription("导出全部记录（ZIP）");
        shareZip.setContentDescription("直接分享记录（ZIP）");
        loadZip.setContentDescription("导入记录（ZIP）");
        local.addView(files, fullWidthMargins(0,0,0,0));
        content.addView(local, fullWidthMargins(0,0,0,10));

        LinearLayout weightCard = sectionCard();
        TextView weightTitle = PhoneUi.section(this,"体重");
        weightTitle.setTypeface(Typeface.DEFAULT_BOLD);
        weightCard.addView(weightTitle, fullWidthMargins(0, 0, 0, 5));
        LinearLayout weightRow = new LinearLayout(this);
        weightRow.setOrientation(LinearLayout.HORIZONTAL); weightRow.setGravity(Gravity.CENTER_VERTICAL);
        Button minus = button("－", COLOR_SURFACE, COLOR_GREEN);
        Button plus = button("＋", COLOR_SURFACE, COLOR_GREEN);
        weightValue = text(selectedWeight + " kg", 17, COLOR_TEXT, Gravity.CENTER);
        weightValue.setTypeface(Typeface.DEFAULT_BOLD);
        weightValue.setMinHeight(dp(48));
        minus.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            selectedWeight = Math.max(PhoneSettingsStore.MIN_WEIGHT_KG, selectedWeight - 1); updateWeight(); }});
        plus.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            selectedWeight = Math.min(PhoneSettingsStore.MAX_WEIGHT_KG, selectedWeight + 1); updateWeight(); }});
        weightRow.addView(minus, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout.LayoutParams valueParams = weighted(1f); valueParams.height = ViewGroup.LayoutParams.WRAP_CONTENT; valueParams.setMargins(dp(8),0,dp(8),0);
        weightRow.addView(weightValue, valueParams); weightRow.addView(plus, new LinearLayout.LayoutParams(dp(48), dp(48)));
        weightCard.addView(weightRow, fullWidthMargins(0, 3, 0, 0));
        Button saveWeight = button("保存体重", COLOR_GREEN, COLOR_ON_ACCENT);
        saveWeight.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            PhoneSettingsStore.saveWeight(SettingsActivity.this, selectedWeight, System.currentTimeMillis());
            Toast.makeText(SettingsActivity.this,
                    "已保存", Toast.LENGTH_SHORT).show();
        }});
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(-2,-2);
        saveParams.leftMargin = dp(8);
        if (getResources().getConfiguration().screenWidthDp >= 360 && getResources().getConfiguration().fontScale <= 1.2f)
            weightRow.addView(saveWeight, saveParams);
        else weightCard.addView(saveWeight, fullWidthMargins(0, 6, 0, 0));
        content.addView(weightCard, fullWidthMargins(0, 0, 0, 10));

        LinearLayout health = sectionCard();
        health.addView(PhoneUi.section(this,"健康互联"),fullWidthMargins(0,0,0,6));
        health.addView(text(HealthExport.NOTICE, 13, COLOR_MUTED, Gravity.START));
        healthStatus = text("", 14, COLOR_TEXT, Gravity.START);
        health.addView(healthStatus, fullWidthMargins(0,8,0,8));
        healthToggle = button("", COLOR_GREEN, COLOR_ON_ACCENT);
        healthToggle.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (HealthExport.enabled(SettingsActivity.this)) {
                    HealthExport.enable(SettingsActivity.this, false);
                    refreshHealth();
                } else requestHealth();
            }
        });
        health.addView(healthToggle, fullWidthMargins(0,0,0,0));
        healthRetry = button("", COLOR_GREEN, COLOR_ON_ACCENT);
        healthRetry.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (!HealthExport.granted(SettingsActivity.this, HealthExport.EXERCISE)) requestHealth();
                else {
                    HealthExport.retry(SettingsActivity.this);
                    mainHandler.postDelayed(new Runnable() { public void run() { refreshHealth(); } }, 1500);
                }
            }
        });
        health.addView(healthRetry, fullWidthMargins(0,8,0,0));
        content.addView(health, fullWidthMargins(0,0,0,10));
        refreshHealth();

        LinearLayout bindingCard = sectionCard();
        TextView bindingTitle = PhoneUi.section(this,"系统蓝牙配对");
        bindingTitle.setTypeface(Typeface.DEFAULT_BOLD);
        bindingCard.addView(bindingTitle, fullWidthMargins(0, 0, 0, 5));
        bindingStatus = text(bindingStatusText(), 13, COLOR_MUTED, Gravity.START);
        bindingCard.addView(bindingStatus, fullWidthMargins(0, 0, 0, 10));
        content.addView(bindingCard, fullWidthMargins(0, 0, 0, 10));

        LinearLayout davCard = sectionCard();
        TextView davTitle = PhoneUi.section(this,"WebDAV 备份");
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
        EditText input = new EditText(this); input.setHint(hint); input.setText(value); input.setTextSize(14);
        input.setTextColor(COLOR_TEXT); input.setHintTextColor(COLOR_MUTED); input.setSingleLine(true);
        input.setMinHeight(dp(48)); input.setPadding(dp(14),0,dp(14),0);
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
        card.setPadding(dp(14), dp(13), dp(14), dp(12));
        card.setBackground(PhoneUi.surface(this,COLOR_SURFACE,14));
        return card;
    }

    private String versionName() { try { return getPackageManager().getPackageInfo(getPackageName(),0).versionName; }
        catch (Exception ignored) { return "--"; } }
    private LinearLayout verticalContent() { LinearLayout v=new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding(dp(14),dp(5),dp(14),dp(18)); v.setBackgroundColor(COLOR_BACKGROUND); return v; }
    private void setScrollable(LinearLayout content) {
        PhoneUi.setScrollableContent(this, content, PhoneUi.TAB_SETTINGS);
    }
    private TextView text(String value,float size,int color,int gravity) { TextView v=new TextView(this); v.setText(value); v.setTextSize(size);
        v.setTextColor(color); v.setGravity(gravity); v.setIncludeFontPadding(false); return v; }
    private Button button(String label,int background,int foreground) {
        return PhoneUi.action(this,label,background,foreground);
    }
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
