package com.fhgnet.patientapp.ui.profile;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.fhgnet.patientapp.R;
import com.fhgnet.patientapp.ui.base.BaseActivity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 帮助页面
 */
public class HelpActivity extends BaseActivity {

    private HelpAdapter adapter;

    public static void start(Context context) {
        Intent intent = new Intent(context, HelpActivity.class);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_help);

        setupToolbar(R.string.help_title, true);

        RecyclerView rv = findViewById(R.id.rvHelp);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new HelpAdapter(buildSections());
        rv.setAdapter(adapter);
    }

    private List<HelpSection> buildSections() {
        List<HelpSection> list = new ArrayList<>();

        list.add(new HelpSection("account", "账号与注册", "ic_person_blue", "#3b82f6",
                Arrays.asList(
                        new Faq("如何注册账号？", "点击\"登录\"页面的\"注册\"按钮，填写用户名、密码、真实姓名等信息，选择所属租户后即可完成注册。注册后医生会在Web端看到您的信息。"),
                        new Faq("患者ID有什么用？", "患者ID是您在系统中的唯一标识，通过这个ID可以在Web端查询您的诊断记录、医生建议等信息。"),
                        new Faq("忘记密码怎么办？", "请联系您的医生或管理员进行密码重置。")
                )));

        list.add(new HelpSection("collection", "心电数据采集", "ic_favorite_pink", "#ec4899",
                Arrays.asList(
                        new Faq("如何采集心电数据？", "进入\"采集记录\"页面，点击\"开始采集\"按钮，边缘端设备会自动采集心电数据并发送到手机，手机端实时展示波形。"),
                        new Faq("采集时需要注意什么？", "采集时请保持安静、放松，避免剧烈运动。确保设备电极贴附正确，不要在电磁干扰强的环境中采集。"),
                        new Faq("采集完成后如何诊断？", "采集完成后点击\"开始诊断\"按钮，系统会将心电数据发送到AI推理服务进行分析，诊断结果会实时展示。"),
                        new Faq("采集失败怎么办？", "请检查边缘端设备是否正常工作，数据传输是否正常，然后重新尝试采集。")
                )));

        list.add(new HelpSection("diagnosis", "AI智能诊断", "ic_ai_purple", "#8b5cf6",
                Arrays.asList(
                        new Faq("AI诊断是什么？", "AI诊断是系统基于深度学习模型对您的心电数据进行智能分析，自动识别心律失常类型，并生成诊断报告。"),
                        new Faq("诊断流程是怎样的？", "系统采用7步诊断流程：分诊评估→AI推理→自我反思→多Agent辩论→诊断解释→人工审核→随访计划，每一步都会实时展示进度。"),
                        new Faq("诊断结果准确吗？", "AI诊断结果仅供参考，系统会在置信度较低时自动提交给医生进行人工审核，确保诊断的可靠性。"),
                        new Faq("如何查看诊断结果？", "诊断完成后，系统会自动展示诊断结论、置信度、风险等级和临床解释。您也可以在\"诊断报告\"页面查看所有历史记录。")
                )));

        list.add(new HelpSection("chat", "AI医生问诊", "ic_chat_blue", "#3b82f6",
                Arrays.asList(
                        new Faq("AI医生问诊是什么？", "AI医生问诊是系统提供的智能健康咨询服务，您可以向AI医生提问健康相关问题，系统会结合您的诊断记录和医学知识库生成个性化回复。"),
                        new Faq("如何使用AI问诊？", "在心电速诊页面诊断完成后，页面底部会自动展开AI问诊区域。您也可以点击主页顶部的\"AI医生\"浮动按钮随时进入问诊。"),
                        new Faq("AI问诊能回答什么？", "AI医生可以回答关于您的诊断结果、健康建议、疾病知识等问题，支持多轮对话。")
                )));

        list.add(new HelpSection("advice", "医生建议", "ic_medical_green", "#4ade80",
                Arrays.asList(
                        new Faq("如何查看医生建议？", "进入\"随访管理\"Tab的\"医生建议\"页面即可查看所有医生给您的建议。"),
                        new Faq("建议有哪些状态？", "建议状态包括：待处理、已确认、已完成。"),
                        new Faq("什么是待处理建议？", "医生刚下发的建议需要您确认，请及时查看并确认。"),
                        new Faq("如何确认建议？", "点击待处理的建议，进入详情后点击\"确认\"按钮即可。")
                )));

        list.add(new HelpSection("followup", "随访计划", "ic_event_purple", "#8b5cf6",
                Arrays.asList(
                        new Faq("什么是随访计划？", "随访计划是医生为您制定的健康监测计划，提醒您按时复诊或进行健康检查。"),
                        new Faq("如何查看随访计划？", "进入\"随访管理\"Tab的\"随访计划\"页面即可查看所有随访计划。"),
                        new Faq("随访有哪些状态？", "随访状态包括：待执行、已完成、已取消。"),
                        new Faq("如何完成随访？", "完成随访相关事项后，点击随访计划进入详情，点击\"完成\"按钮即可。"),
                        new Faq("随访过期了怎么办？", "如果随访计划已过期，请联系您的医生重新安排随访时间。")
                )));

        list.add(new HelpSection("history", "历史记录与报告", "ic_description_blue", "#f97316",
                Arrays.asList(
                        new Faq("如何查看历史诊断记录？", "进入\"诊断报告\"页面即可查看所有历史诊断记录。"),
                        new Faq("诊断结果中的风险等级是什么意思？", "风险等级分为：低风险（绿色）、中风险（橙色）、高风险（红色）。高风险表示需要立即就医，中风险建议尽快复查，低风险表示基本正常。"),
                        new Faq("健康趋势图怎么看？", "在健康监测Tab点击\"趋势\"卡片进入健康趋势页，展示您一段时间内心电数据的变化趋势，统计平均值、最大值、最小值。"),
                        new Faq("如何查看诊断详情？", "点击任意一条诊断记录，进入详情页可查看完整信息、ECG波形回放和关联的医生建议。")
                )));

        list.add(new HelpSection("devices", "设备管理", "ic_devices_orange", "#06b6d4",
                Arrays.asList(
                        new Faq("支持哪些设备？", "系统支持多种边缘端心电采集设备，具体请咨询您的医生或管理员。"),
                        new Faq("如何绑定设备？", "进入\"设备管理\"页面，点击\"绑定设备\"按钮，按照提示完成设备绑定。"),
                        new Faq("如何解绑设备？", "进入\"设备管理\"页面，点击设备列表中的\"解绑\"按钮即可。"),
                        new Faq("可以同时连接多个设备吗？", "可以，您可以绑定多个设备，采集时选择需要使用的设备即可。")
                )));

        list.add(new HelpSection("security", "安全与隐私", "ic_lock_green", "#10b981",
                Arrays.asList(
                        new Faq("我的数据安全吗？", "您的所有数据都经过加密存储和传输，严格遵守医疗数据安全相关法规。"),
                        new Faq("谁能看到我的数据？", "只有您和您授权的医生可以查看您的健康数据，系统通过权限控制确保数据隔离。"),
                        new Faq("如何保护账号安全？", "请使用强密码，定期更换密码，不要在公共设备上登录您的账号。")
                )));

        return list;
    }

    // ============ Data classes ============

    static class HelpSection {
        String id;
        String title;
        String iconName;
        String colorHex;
        List<Faq> questions;

        HelpSection(String id, String title, String iconName, String colorHex, List<Faq> questions) {
            this.id = id;
            this.title = title;
            this.iconName = iconName;
            this.colorHex = colorHex;
            this.questions = questions;
        }
    }

    static class Faq {
        String question;
        String answer;

        Faq(String question, String answer) {
            this.question = question;
            this.answer = answer;
        }
    }

    // ============ Adapter ============

    static class HelpAdapter extends RecyclerView.Adapter<HelpAdapter.SectionVH> {
        private final List<HelpSection> sections;
        private final List<Boolean> expanded;

        HelpAdapter(List<HelpSection> sections) {
            this.sections = sections;
            this.expanded = new ArrayList<>();
            for (int i = 0; i < sections.size(); i++) expanded.add(false);
        }

        @NonNull
        @Override
        public SectionVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_help_section, parent, false);
            return new SectionVH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull SectionVH holder, int position) {
            HelpSection section = sections.get(position);
            boolean isExpanded = Boolean.TRUE.equals(expanded.get(position));

            holder.tvTitle.setText(section.title);
            holder.ivExpand.setImageResource(isExpanded
                    ? R.drawable.ic_expand_less : R.drawable.ic_expand_more);

            // 切换图标颜色
            int color = android.graphics.Color.parseColor(section.colorHex);
            // 这里简化处理，使用默认图标
            holder.llContent.setVisibility(isExpanded ? View.VISIBLE : View.GONE);

            // 渲染问答列表
            holder.llContent.removeAllViews();
            if (isExpanded) {
                for (Faq faq : section.questions) {
                    View faqView = LayoutInflater.from(holder.itemView.getContext())
                            .inflate(R.layout.item_help_faq, holder.llContent, false);
                    ((TextView) faqView.findViewById(R.id.tvQuestion)).setText(faq.question);
                    ((TextView) faqView.findViewById(R.id.tvAnswer)).setText(faq.answer);
                    holder.llContent.addView(faqView);
                }
            }

            holder.itemView.setOnClickListener(v -> {
                int pos = holder.getAdapterPosition();
                if (pos == RecyclerView.NO_POSITION) return;
                expanded.set(pos, !expanded.get(pos));
                notifyItemChanged(pos);
            });
        }

        @Override
        public int getItemCount() {
            return sections.size();
        }

        static class SectionVH extends RecyclerView.ViewHolder {
            TextView tvTitle;
            android.widget.ImageView ivExpand;
            LinearLayout llContent;

            SectionVH(@NonNull View itemView) {
                super(itemView);
                tvTitle = itemView.findViewById(R.id.tvSectionTitle);
                ivExpand = itemView.findViewById(R.id.ivExpand);
                llContent = itemView.findViewById(R.id.llSectionContent);
            }
        }
    }
}
