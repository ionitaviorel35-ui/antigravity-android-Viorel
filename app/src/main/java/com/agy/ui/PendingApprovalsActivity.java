package com.agy.ui;

import android.app.Activity;
import android.app.NotificationManager;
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

import com.agy.gateway.handlers.ExecHandler;
import com.agy.gateway.handlers.NativeExecApprovalManager;

import java.util.List;

/**
 * Native Android screen listing all PENDING command approval requests.
 * Allows explicit individual APPROVE or REJECT actions even when notifications are disabled.
 */
public final class PendingApprovalsActivity extends Activity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout listContainer;
    private TextView emptyText;

    private final Runnable refreshTicker = new Runnable() {
        @Override
        public void run() {
            refreshList();
            handler.postDelayed(this, 1000L);
        }
    };

    public static Intent createIntent(Context context) {
        Intent intent = new Intent(context, PendingApprovalsActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        int pad = dp(16);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#121212"));
        root.setPadding(pad, pad, pad, pad);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("Pending Command Approvals");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        header.addView(title);

        Button closeBtn = new Button(this);
        closeBtn.setText("Close");
        closeBtn.setOnClickListener(v -> finish());
        header.addView(closeBtn);

        root.addView(header);

        emptyText = new TextView(this);
        emptyText.setText("No pending command approval requests.");
        emptyText.setTextColor(Color.parseColor("#9E9E9E"));
        emptyText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        emptyText.setPadding(0, dp(24), 0, 0);
        root.addView(emptyText);

        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));

        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listContainer);
        root.addView(scroll);

        setContentView(root);
        refreshList();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshList();
        handler.post(refreshTicker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(refreshTicker);
    }

    private void refreshList() {
        List<NativeExecApprovalManager.ExecRequest> pending =
                NativeExecApprovalManager.getInstance().getPendingRequests();

        listContainer.removeAllViews();
        if (pending.isEmpty()) {
            emptyText.setVisibility(android.view.View.VISIBLE);
            return;
        }
        emptyText.setVisibility(android.view.View.GONE);

        long now = System.currentTimeMillis();
        for (NativeExecApprovalManager.ExecRequest req : pending) {
            listContainer.addView(buildRequestCard(req, now));
        }
    }

    private LinearLayout buildRequestCard(NativeExecApprovalManager.ExecRequest req, long nowMs) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundColor(Color.parseColor("#1E1E1E"));
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardParams.setMargins(0, dp(8), 0, dp(8));
        card.setLayoutParams(cardParams);

        long remainingSec = Math.max(0L, (req.expiresAtMs - nowMs) / 1000L);
        String method = req.useRish ? "Shizuku (rish)" : "Shell (/system/bin/sh)";

        TextView meta = new TextView(this);
        meta.setText(method + "  •  Expires in " + remainingSec + "s");
        meta.setTextColor(Color.parseColor("#FFB74D"));
        meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        meta.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(meta);

        TextView cwdView = new TextView(this);
        cwdView.setText("cwd: " + req.cwd);
        cwdView.setTextColor(Color.parseColor("#90CAF9"));
        cwdView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        cwdView.setPadding(0, dp(4), 0, dp(6));
        card.addView(cwdView);

        TextView cmdView = new TextView(this);
        cmdView.setText(req.cmd);
        cmdView.setTextColor(Color.parseColor("#E0E0E0"));
        cmdView.setTypeface(Typeface.MONOSPACE);
        cmdView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        cmdView.setTextIsSelectable(true);
        cmdView.setBackgroundColor(Color.parseColor("#121212"));
        cmdView.setPadding(dp(8), dp(8), dp(8), dp(8));
        card.addView(cmdView);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionParams.setMargins(0, dp(10), 0, 0);
        actions.setLayoutParams(actionParams);

        Button rejectBtn = new Button(this);
        rejectBtn.setText("REJECT");
        rejectBtn.setBackgroundColor(Color.parseColor("#B71C1C"));
        rejectBtn.setTextColor(Color.WHITE);
        LinearLayout.LayoutParams rejParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        rejParams.setMargins(0, 0, dp(6), 0);
        rejectBtn.setLayoutParams(rejParams);
        rejectBtn.setOnClickListener(v -> {
            NativeExecApprovalManager.getInstance().reject(req.requestId);
            cancelNotification(req.requestId);
            refreshList();
        });

        Button approveBtn = new Button(this);
        approveBtn.setText("APPROVE");
        approveBtn.setBackgroundColor(Color.parseColor("#1B5E20"));
        approveBtn.setTextColor(Color.WHITE);
        LinearLayout.LayoutParams appParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        appParams.setMargins(dp(6), 0, 0, 0);
        approveBtn.setLayoutParams(appParams);
        approveBtn.setOnClickListener(v -> {
            ExecHandler.executeApprovedRequest(getApplicationContext(), req.requestId);
            cancelNotification(req.requestId);
            refreshList();
        });

        actions.addView(rejectBtn);
        actions.addView(approveBtn);
        card.addView(actions);

        return card;
    }

    private void cancelNotification(String requestId) {
        if (requestId == null) return;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.cancel(requestId.hashCode());
        }
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }
}
