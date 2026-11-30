package com.pwp.coreclient.admin;

import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Вкладка «Обращения» — вся разборка в одном месте: переключатель «Жалобы» ({@link ReportsTab}: жалобы и просьбы о
 * помощи) / «Баги и идеи» ({@link FeedbackTab}, только ADMIN+) со счётчиками ждущих. Везде — переписка с игроком.
 */
@OnlyIn(Dist.CLIENT)
public class TicketsTab implements AdminTab {
    private final ReportsTab reports;
    /** null — нет прав: переключателя нет, только жалобы. */
    private final FeedbackTab feedback;

    private boolean showFeedback;
    private Host host;

    public TicketsTab(ReportsTab reports, FeedbackTab feedback) {
        this.reports = reports;
        this.feedback = feedback;
    }

    @Override
    public boolean wide() {
        return true;
    }

    @Override
    public void init(Host host, Rect area) {
        this.host = host;
        if (feedback == null) {
            reports.init(host, area);
            return;
        }
        reports.attach(host);
        feedback.attach(host);
        Rect[] v = Flow.column(area, Spacing.XS, Flow.Justify.START, Spacing.BUTTON_SMALL_HEIGHT, Flow.flex(1));
        Rect[] f = Flow.row(v[0], Spacing.XS, Flow.Justify.START, Flow.flex(1), Flow.flex(1));
        UIButton left = section("reports", false, reports.waiting());
        UIButton right = section("feedback", true, feedback.waiting());
        left.setBounds(f[0]);
        right.setBounds(f[1]);
        host.add(left);
        host.add(right);
        if (showFeedback) feedback.init(host, v[1]);
        else reports.init(host, v[1]);
    }

    private UIButton section(String id, boolean value, int waiting) {
        return new UIButton(Component.translatable("pwp_core.admin.tickets." + id, waiting), () -> {
                    if (showFeedback == value) return;
                    showFeedback = value;
                    host.relayout();
                })
                .style(showFeedback == value ? UIButton.Style.ACCENT : UIButton.Style.DARK)
                .selected(showFeedback == value);
    }

    @Override
    public void onData(String type, String json) {
        reports.onData(type, json);
        if (feedback != null) feedback.onData(type, json);
    }

    @Override
    public void tick() {
        reports.tick();
        if (feedback != null) feedback.tick();
    }

    @Override
    public void onShown() {
        reports.onShown();
        if (feedback != null) feedback.onShown();
    }
}
