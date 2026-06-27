package com.fhgnet.patientapp.ui.chat;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.fhgnet.patientapp.R;
import com.fhgnet.patientapp.data.model.ApiResponse;
import com.fhgnet.patientapp.ui.base.BaseActivity;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * AI 医生问诊 — 全局聊天入口
 * 支持查询患者数据 + 联网搜索
 */
public class AiChatActivity extends BaseActivity {

    private LinearLayout llMessages;
    private EditText etInput;
    private View btnSend;
    private TextView tvEmpty;

    private final List<JsonObject> chatHistory = new ArrayList<>();
    private boolean isLoading = false;

    public static void start(Context context) {
        Intent intent = new Intent(context, AiChatActivity.class);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ai_chat);
        setupToolbar("AI 医生", true);

        llMessages = findViewById(R.id.llMessages);
        etInput = findViewById(R.id.etInput);
        btnSend = findViewById(R.id.btnSend);
        tvEmpty = findViewById(R.id.tvEmpty);

        btnSend.setOnClickListener(v -> sendMessage());

        // 显示欢迎消息
        addMessage("assistant", "您好！我是您的 AI 健康助手。\n\n您可以问我任何关于健康的问题，例如：\n• \"我的历史诊断记录有哪些？\"\n• \"最近的心电检查结果如何？\"\n• \"高血压患者日常生活中要注意什么？\"\n• \"搜索最新的心律失常治疗方法\"\n\n我会查询您的健康数据、搜索最新的医学信息来为您解答。");
    }

    private void sendMessage() {
        if (isLoading) return;
        String message = etInput.getText().toString().trim();
        if (message.isEmpty()) return;

        etInput.setText("");
        tvEmpty.setVisibility(View.GONE);
        addMessage("user", message);

        isLoading = true;
        btnSend.setEnabled(false);

        // 添加"正在思考..."提示
        View loadingView = LayoutInflater.from(this)
                .inflate(R.layout.item_chat_bubble, llMessages, false);
        TextView tvRole = loadingView.findViewById(R.id.tvRole);
        TextView tvContent = loadingView.findViewById(R.id.tvContent);
        View bubbleBg = loadingView.findViewById(R.id.bubble);

        tvRole.setText("AI 医生");
        tvRole.setTextColor(getResources().getColor(R.color.green, null));
        tvContent.setText("正在思考，请稍候...");
        bubbleBg.setBackgroundResource(R.drawable.bg_icon_green_light);
        loadingView.setTag("loading");
        llMessages.addView(loadingView);

        new Thread(() -> {
            try {
                String patientId = auth.getPatientId();
                if (TextUtils.isEmpty(patientId)) {
                    runOnUi(() -> {
                        removeLoading();
                        addMessage("assistant", "请先登录后再使用 AI 医生问诊功能。");
                        btnSend.setEnabled(true);
                        isLoading = false;
                    });
                    return;
                }

                // 构建聊天历史
                JsonArray history = new JsonArray();
                for (JsonObject msg : chatHistory) {
                    history.add(msg);
                }

                ApiResponse<JsonObject> response = api.aiChat(patientId, message, null, history);
                JsonObject data = response.getData();
                String reply = "抱歉，AI 医生暂时无法回答。";

                if (data != null && data.has("reply")) {
                    reply = data.get("reply").getAsString();
                }

                final String finalReply = reply;
                runOnUi(() -> {
                    removeLoading();
                    addMessage("assistant", finalReply);
                    btnSend.setEnabled(true);
                    isLoading = false;
                });

            } catch (Exception e) {
                runOnUi(() -> {
                    removeLoading();
                    addMessage("assistant", "网络连接失败，请检查网络后重试。\n\n" +
                            (e.getMessage() != null ? e.getMessage() : ""));
                    btnSend.setEnabled(true);
                    isLoading = false;
                });
            }
        }).start();
    }

    private void removeLoading() {
        View loading = llMessages.findViewWithTag("loading");
        if (loading != null) {
            llMessages.removeView(loading);
        }
    }

    private void addMessage(String role, String content) {
        JsonObject msg = new JsonObject();
        msg.addProperty("role", role);
        msg.addProperty("content", content);
        chatHistory.add(msg);

        View bubble = LayoutInflater.from(this)
                .inflate(R.layout.item_chat_bubble, llMessages, false);

        TextView tvRole = bubble.findViewById(R.id.tvRole);
        TextView tvContent = bubble.findViewById(R.id.tvContent);
        View bubbleBg = bubble.findViewById(R.id.bubble);

        if ("user".equals(role)) {
            tvRole.setText("您");
            tvRole.setTextColor(getResources().getColor(R.color.blue, null));
            tvContent.setText(content);
            bubbleBg.setBackgroundResource(R.drawable.bg_icon_blue_light);
        } else {
            tvRole.setText("AI 医生");
            tvRole.setTextColor(getResources().getColor(R.color.green, null));
            tvContent.setText(content);
            bubbleBg.setBackgroundResource(R.drawable.bg_icon_green_light);
        }

        llMessages.addView(bubble);
    }
}
