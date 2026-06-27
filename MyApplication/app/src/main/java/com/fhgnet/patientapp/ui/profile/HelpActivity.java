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
                        new Faq("如何注册账号？", "点击\"登录\"页面的\"注册\"按钮，填写用户名、密码、真实姓名等信息，选择所属租户后即可完成注册。"),
                        new Faq("患者ID有什么用？", "患者ID是您在系统中的唯一标识，通过这个ID可以在Web端查询您的诊断记录、医生建议等信息。"),
                        new Faq("如何在Web端查看我的信息？", "您可以在Web端的患者诊断页面，输入您的患者ID进行查询，即可看到所有相关的诊断记录。"),
                        new Faq("忘记密码怎么办？", "请联系您的医生或管理员进行密码重置。")
                )));

        list.add(new HelpSection("collection", "心电数据采集", "ic_favorite_pink", "#ec4899",
                Arrays.asList(
                        new Faq("如何添加心电设备？", "进入\"我的设备\"页面，点击右上角\"+\"按钮，选择设备类型并按照提示连接设备。"),
                        new Faq("如何采集心电数据？", "在\"采集\"页面，确保设备已连接，点击\"开始采集\"按钮，保持安静，等待采集完成。"),
                        new Faq("采集时需要注意什么？", "采集时请保持安静、放松，避免剧烈运动。确保设备电极贴附正确，不要在电磁干扰强的环境中采集。"),
                        new Faq("数据多久分析完成？", "一般情况下，数据上传后会在1-2分钟内完成分析，分析结果会显示在历史记录中。"),
                        new Faq("采集失败怎么办？", "请检查设备是否正常连接，电极是否正确贴附，然后重新尝试采集。")
                )));

        list.add(new HelpSection("advice", "医生建议", "ic_medical_green", "#4ade80",
                Arrays.asList(
                        new Faq("如何查看医生建议？", "进入\"建议\"页面即可查看所有医生给您的建议。"),
                        new Faq("建议有哪些状态？", "建议状态包括：待确认、已确认、已完成、已过期。"),
                        new Faq("什么是待确认建议？", "医生刚下发的建议需要您确认阅读，请及时查看并确认。"),
                        new Faq("如何确认建议？", "点击待确认的建议，进入详情页后点击\"确认\"按钮即可。")
                )));

        list.add(new HelpSection("followup", "随访计划", "ic_event_purple", "#8b5cf6",
                Arrays.asList(
                        new Faq("什么是随访计划？", "随访计划是医生为您制定的健康监测计划，提醒您按时复诊或进行健康检查。"),
                        new Faq("如何查看随访计划？", "进入\"随访\"页面即可查看所有随访计划。"),
                        new Faq("随访有哪些状态？", "随访状态包括：待执行、已完成、已取消。"),
                        new Faq("如何完成随访？", "完成随访相关事项后，点击随访计划进入详情页，点击\"完成\"按钮即可。"),
                        new Faq("随访过期了怎么办？", "如果随访计划已过期，请联系您的医生重新安排随访时间。")
                )));

        list.add(new HelpSection("history", "历史记录与报告", "ic_description_blue", "#f97316",
                Arrays.asList(
                        new Faq("如何查看历史诊断记录？", "进入\"诊断报告\"页面即可查看所有历史诊断记录。"),
                        new Faq("如何导出诊断报告？", "进入诊断报告详情页，点击\"导出报告\"按钮即可生成PDF格式的报告。"),
                        new Faq("诊断结果中的风险等级是什么意思？", "风险等级分为：低风险、中风险、高风险。高风险表示需要立即就医，中风险建议咨询医生，低风险表示基本正常。"),
                        new Faq("健康趋势图怎么看？", "健康趋势图展示了您一段时间内心电数据的变化趋势，可以帮助您了解健康状况的变化。")
                )));

        list.add(new HelpSection("devices", "设备管理", "ic_devices_orange", "#06b6d4",
                Arrays.asList(
                        new Faq("支持哪些设备？", "系统支持多种心电采集设备，具体请咨询您的医生或管理员。"),
                        new Faq("如何解绑设备？", "进入\"我的设备\"页面，长按设备或点击设备详情中的\"解绑\"按钮即可。"),
                        new Faq("设备离线怎么办？", "请检查设备是否开机、电量是否充足、蓝牙是否正常连接。"),
                        new Faq("可以同时连接多个设备吗？", "可以，您可以绑定多个设备，采集时选择需要使用的设备即可。")
                )));

        list.add(new HelpSection("security", "安全与隐私", "ic_lock_green", "#10b981",
                Arrays.asList(
                        new Faq("我的数据安全吗？", "您的所有数据都经过加密存储和传输，严格遵守医疗数据安全相关法规。"),
                        new Faq("谁能看到我的数据？", "只有您和您授权的医生可以查看您的健康数据。"),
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
