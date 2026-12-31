package com.iamzz.picklewatch.phone;

public final class HealthPrivacyActivity extends android.app.Activity {
    @Override protected void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        new android.app.AlertDialog.Builder(this).setTitle("健康数据使用说明")
                .setMessage(HealthExport.NOTICE + "\n同步编号和版本标记仅保存在本机。关闭开关清除待写任务，不删除已写数据。可在系统健康互联中撤销权限或删除数据。")
                .setPositiveButton(android.R.string.ok, null).setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
                    public void onDismiss(android.content.DialogInterface d) { finish(); }
                }).show();
    }
}