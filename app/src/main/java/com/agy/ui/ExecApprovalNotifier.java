package com.agy.ui;

import android.Manifest;
import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

import com.agy.gateway.handlers.NativeExecApprovalManager;

import java.util.List;

/**
 * Presents native Android approval UI: launches ExecApprovalActivity directly when in foreground,
 * or posts a notification with a PendingIntent when in background.
 */
public final class ExecApprovalNotifier {

    private static final String TAG = "ExecApprovalNotifier";
    private static final String CHANNEL_ID = "agy_exec_approval";

    private ExecApprovalNotifier() {}

    public static void notifyPending(Context context, NativeExecApprovalManager.ExecRequest req) {
        if (context == null || req == null) {
            return;
        }
        Context appCtx = context.getApplicationContext();
        Intent approvalIntent = ExecApprovalActivity.createIntent(appCtx, req.requestId);

        if (isAppInForeground(appCtx)) {
            try {
                appCtx.startActivity(approvalIntent);
                return;
            } catch (Exception e) {
                Log.w(TAG, "Foreground activity launch failed, falling back to notification: " + e.getMessage());
            }
        }

        postNotification(appCtx, req, approvalIntent);
    }

    private static boolean isAppInForeground(Context context) {
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return false;
            List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
            if (procs == null) return false;
            String pkg = context.getPackageName();
            for (ActivityManager.RunningAppProcessInfo proc : procs) {
                if (pkg.equals(proc.processName)
                        && proc.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private static void postNotification(Context context, NativeExecApprovalManager.ExecRequest req, Intent intent) {
        if (Build.VERSION.SDK_INT >= 33) {
            if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                Log.w(TAG, "POST_NOTIFICATIONS permission not granted; request remains PENDING until user opens app");
                return;
            }
        }

        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Command Execution Approval",
                    NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("Requires explicit user approval before executing commands");
            nm.createNotificationChannel(channel);
        }

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pi = PendingIntent.getActivity(context, req.requestId.hashCode(), intent, flags);

        String method = req.useRish ? "Shizuku/rish" : "Shell";
        String preview = req.cmd.length() > 80 ? req.cmd.substring(0, 80) + "..." : req.cmd;

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(context, CHANNEL_ID)
                : new Notification.Builder(context);

        builder.setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("Approve " + method + " Command?")
                .setContentText(preview)
                .setStyle(new Notification.BigTextStyle().bigText(req.cmd))
                .setPriority(Notification.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi);

        nm.notify(req.requestId.hashCode(), builder.build());
    }
}
