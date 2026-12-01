package com.agy.ui;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.agy.gateway.handlers.ExecHandler;
import com.agy.gateway.handlers.NativeExecApprovalManager;

/**
 * Native Android approval screen for pending command execution requests.
 * Never executes a command on display; requires explicit user tap on APPROVE.
 */
public final class ExecApprovalActivity extends Activity {

    public static final String EXTRA_REQUEST_ID = "extra_request_id";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private String requestId;
    private TextView waitingText;
    private TextView statusText;
    private Button approveBtn;
    private Button rejectBtn;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateWaitingAndStatus();
            handler.postDelayed(this, 1000L);
        }
    };

    public static Intent createIntent(Context context, String requestId) {
        Intent intent = new Intent(context, ExecApprovalActivity.class);
        intent.putExtra(EXTRA_REQUEST_ID, requestId);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestId = getIntent() != null ? getIntent().getStringExtra(EXTRA_REQUEST_ID) : null;

        NativeExecApprovalManager.ExecRequest req =
                NativeExecApprovalManager.getInstance().getRequest(requestId);
        if (req == null) {
            Toast.makeText(this, "Approval request not found", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        cancelNotification();

        int pad = dp(16);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#121212"));
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("Command Execution Approval");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        statusText = new TextView(this);
        statusText.setTextColor(Color.parseColor("#FFB74D"));
        statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        statusText.setPadding(0, dp(6), 0, dp(4));
        root.addView(statusText);

        waitingText = new TextView(this);
        waitingText.setTextColor(Color.parseColor("#BDBDBD"));
        waitingText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        waitingText.setPadding(0, 0, 0, dp(12));
        root.addView(waitingText);

        addLabel(root, "Execution Method");
        addValue(root, req.useRish ? "Shizuku (rish)" : "Shell (/system/bin/sh)");

        addLabel(root, "Working Directory (cwd)");
        addValue(root, req.cwd);

        addLabel(root, "Command");
        ScrollView cmdScroll = new ScrollView(this);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f);
        scrollParams.setMargins(0, dp(4), 0, dp(8));
        cmdScroll.setLayoutParams(scrollParams);
        cmdScroll.setBackgroundColor(Color.parseColor("#1E1E1E"));
        cmdScroll.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView cmdText = new TextView(this);
        cmdText.setText(req.cmd);
        cmdText.setTextColor(Color.parseColor("#E0E0E0"));
        cmdText.setTypeface(Typeface.MONOSPACE);
        cmdText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        cmdText.setTextIsSelectable(true);
        cmdScroll.addView(cmdText);
        root.addView(cmdScroll);

        Button copyBtn = new Button(this);
        copyBtn.setText("Copy Command");
        copyBtn.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("command", req.cmd));
                Toast.makeText(this, "Command copied", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(copyBtn);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionParams.setMargins(0, dp(12), 0, 0);
        actions.setLayoutParams(actionParams);

        rejectBtn = new Button(this);
        rejectBtn.setText("REJECT");
        rejectBtn.setBackgroundColor(Color.parseColor("#B71C1C"));
        rejectBtn.setTextColor(Color.WHITE);
        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        btnParams.setMargins(0, 0, dp(8), 0);
        rejectBtn.setLayoutParams(btnParams);
        rejectBtn.setOnClickListener(v -> {
            NativeExecApprovalManager.getInstance().reject(requestId);
            cancelNotification();
            finish();
        });

        approveBtn = new Button(this);
        approveBtn.setText("APPROVE");
        approveBtn.setBackgroundColor(Color.parseColor("#1B5E20"));
        approveBtn.setTextColor(Color.WHITE);
        LinearLayout.LayoutParams approveParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        approveParams.setMargins(dp(8), 0, 0, 0);
        approveBtn.setLayoutParams(approveParams);
        approveBtn.setOnClickListener(v -> {
            ExecHandler.executeApprovedRequest(getApplicationContext(), requestId);
            cancelNotification();
            finish();
        });

        actions.addView(rejectBtn);
        actions.addView(approveBtn);
        root.addView(actions);

        setContentView(root);
        updateWaitingAndStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
    }

    private void updateWaitingAndStatus() {
        NativeExecApprovalManager.ExecRequest req =
                NativeExecApprovalManager.getInstance().getRequest(requestId);
        if (req == null) {
            finish();
            return;
        }
        long waitedSec = Math.max(0L, (System.currentTimeMillis() - req.createdAtMs) / 1000L);
        NativeExecApprovalManager.Status status = req.getStatus();
        statusText.setText("Status: " + status.name());
        waitingText.setText("Waiting: " + waitedSec + "s");
        boolean pending = (status == NativeExecApprovalManager.Status.PENDING);
        approveBtn.setEnabled(pending);
        rejectBtn.setEnabled(pending);
    }

    private void cancelNotification() {
        if (requestId == null) return;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.cancel(requestId.hashCode());
        }
    }

    private void addLabel(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#90CAF9"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, dp(6), 0, dp(2));
        parent.addView(tv);
    }

    private void addValue(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setPadding(0, 0, 0, dp(6));
        parent.addView(tv);
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }
}
