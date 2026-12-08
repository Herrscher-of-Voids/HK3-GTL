package com.sirin.hk3gtl.client.bootstrap;

import com.sirin.hk3gtl.client.gui.Hk3FittedScreen;
import com.sirin.hk3gtl.common.bootstrap.Hk3WelcomeState;
import com.sirin.hk3gtl.common.narrative.Hk3ApprovedProse;
import com.sirin.hk3gtl.common.phone.Hk3PhoneLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

public class Hk3ModWelcomeScreen extends Hk3FittedScreen {
    private static final int PANEL_W = 420, PANEL_H = 300, INSET = 14;
    private static final int CONTENT_W = PANEL_W - 2 * INSET;
    private static final int BODY_TOP = 76, BODY_H = 136, TOOLS_Y = 219;
    private static final int ACCENT = 0xFF77DEEF, TEXT = 0xFFE7EEF7, MUTED = 0xFFB0BECD;
    private static final List<String> TABS = List.of("about", "health", "history", "feedback", "changelog", "credits");
    private static final int TAB_GAP = 2, TAB_STRIDE = (CONTENT_W + TAB_GAP) / TABS.size();
    private static final String QQ_GROUP = "758974004";
    private static final List<String> CREDITS = List.of(
            "空之律者-西琳大人", "MuYi0552", "自己这种西瓜", "小川", "提莫", "黄昏燒云", "[灵初]无终轮回·正理");
    private final String modVersion, contentId;
    private final List<String> statusLines;
    private final Screen parent;
    private final ClientPacketListener connection;
    private final boolean loadIssue;
    private final List<String> bodyLines = new ArrayList<>();
    private final List<FormattedCharSequence> wrappedLines = new ArrayList<>();
    private String tab = TABS.get(0);
    private int page, history, perPage;

    public Hk3ModWelcomeScreen(String version, List<String> status, Screen parent) {
        super(Component.translatable("hk3gtl.welcome.title"), PANEL_W + 24, PANEL_H + 24);
        this.modVersion = version;
        this.statusLines = List.copyOf(status);
        this.parent = parent;
        this.connection = Minecraft.getInstance().getConnection();
        this.loadIssue = status.stream().anyMatch(s -> s.matches("(?:items|blocks|fluids|industrial_machines|recipe_types|gtceu):fail(?::.*)?"));
        this.contentId = status.stream().filter(s -> s.startsWith("content:")).map(s -> s.substring(8)).findFirst().orElse("");
    }

    public static void open(String version, List<String> status) { Hk3WelcomeClient.offer(version, status); }
    public static void open(String version, List<String> status, Object connection) { Hk3WelcomeClient.offer(version, status, connection); }
    Screen returnScreen() { return parent; }

    @Override protected void initFitted() {
        clearWidgets();
        int x = (width - PANEL_W) / 2, y = (height - PANEL_H) / 2;
        for (int i = 0; i < TABS.size(); i++) {
            String selected = TABS.get(i);
            var button = addRenderableWidget(Button.builder(Component.translatable("hk3gtl.welcome.tab." + selected), b -> {
                tab = selected; page = 0; initFitted();
            }).bounds(x + INSET + i * TAB_STRIDE, y + 42, TAB_STRIDE - TAB_GAP, 20).build());
            button.active = !tab.equals(selected);
        }
        buildBodyLines();
        wrappedLines.clear();
        for (String line : bodyLines) {
            if (line.isEmpty()) wrappedLines.add(FormattedCharSequence.EMPTY);
            else wrappedLines.addAll(font.split(Component.literal(line), CONTENT_W));
        }
        perPage = Math.max(1, BODY_H / (font.lineHeight + 2));
        page = Math.max(0, Math.min(page, pages() - 1));
        if (pages() > 1) {
            addRenderableWidget(Button.builder(Component.translatable("hk3gtl.welcome.previous"), b -> turn(-1))
                    .bounds(x + 218, y + TOOLS_Y, 60, 20).build()).active = page > 0;
            addRenderableWidget(Button.builder(Component.translatable("hk3gtl.welcome.next"), b -> turn(1))
                    .bounds(x + 346, y + TOOLS_Y, 60, 20).build()).active = page + 1 < pages();
        }
        if (tab.equals("history")) {
            addRenderableWidget(Button.builder(Component.translatable("hk3gtl.welcome.history_switch", historyVersion()), b -> {
                history = (history + 1) % Hk3WelcomeState.HISTORY.size();
                page = 0; initFitted();
            }).bounds(x + INSET, y + TOOLS_Y, 162, 20).build());
        } else if (tab.equals("feedback")) {
            addRenderableWidget(Button.builder(Component.translatable("hk3gtl.welcome.copy_feedback"), b -> {
                if (minecraft != null) minecraft.keyboardHandler.setClipboard(I18n.get("hk3gtl.welcome.feedback_template", modVersion));
                b.setMessage(Component.translatable("hk3gtl.welcome.copied"));
            }).bounds(x + INSET, y + TOOLS_Y, 162, 20).build());
        }
        addRenderableWidget(Button.builder(Component.translatable("hk3gtl.welcome.copy_group"), b -> {
            minecraft.keyboardHandler.setClipboard(QQ_GROUP);
            b.setMessage(Component.translatable("hk3gtl.welcome.copied"));
        }).bounds(x + PANEL_W - INSET - 100, y + 248, 100, 20).build());
        addRenderableWidget(Button.builder(Component.translatable(parent == null ? "hk3gtl.prose.update_ack" : "hk3gtl.welcome.ack_return"), b -> {
            if (minecraft != null && connection != null && minecraft.getConnection() == connection && !contentId.isEmpty()) {
                minecraft.getConnection().sendCommand("hk3updates acknowledge " + contentId);
                onClose();
            }
        }).bounds(x + INSET, y + 274, 192, 20).build()).active = !tab.equals("history") && !contentId.isEmpty();
        addRenderableWidget(Button.builder(Component.translatable(parent == null ? "hk3gtl.prose.update_later" : "hk3gtl.welcome.return"), b -> onClose())
                .bounds(x + 214, y + 274, 192, 20).build());
    }

    private int pages() { return Hk3PhoneLayout.pages(wrappedLines.size(), perPage); }
    private void turn(int delta) { page = Math.max(0, Math.min(page + delta, pages() - 1)); initFitted(); }
    private String historyVersion() { return Hk3WelcomeState.HISTORY.get(history); }

    @Override public void renderFitted(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        renderBackground(gui);
        int x = (width - PANEL_W) / 2, y = (height - PANEL_H) / 2;
        int left = x + INSET, right = x + PANEL_W - INSET;
        gui.fill(x, y, x + PANEL_W, y + PANEL_H, 0xFA101820);
        gui.fill(x, y, x + PANEL_W, y + 2, ACCENT);
        gui.drawString(font, title, left, y + 12, ACCENT, false);
        var version = Component.translatable("hk3gtl.welcome.subtitle", modVersion);
        gui.drawString(font, version, right - font.width(version), y + 12, MUTED, false);
        if (loadIssue) gui.drawString(font, Component.translatable("hk3gtl.welcome.health_warning"), left, y + 27, 0xFFFFA2A2, false);
        int tabX = left + TABS.indexOf(tab) * TAB_STRIDE;
        gui.fill(tabX, y + 63, tabX + TAB_STRIDE - TAB_GAP, y + 65, ACCENT);

        fittedScissor(gui, left, y + BODY_TOP, left + CONTENT_W, y + BODY_TOP + BODY_H);
        int from = page * perPage, to = Math.min(wrappedLines.size(), from + perPage);
        for (int i = from; i < to; i++) {
            gui.drawString(font, wrappedLines.get(i), left, y + BODY_TOP + (i - from) * (font.lineHeight + 2), TEXT, false);
        }
        gui.disableScissor();
        if (pages() > 1) gui.drawCenteredString(font, (page + 1) + " / " + pages(), x + 312, y + 225, MUTED);
        gui.fill(left, y + 243, right, y + 244, 0xFF394955);
        gui.drawString(font, Component.translatable("hk3gtl.welcome.qq_group", QQ_GROUP), left, y + 254, ACCENT, false);
        super.renderFitted(gui, mouseX, mouseY, partialTick);
    }

    @Override public boolean scrollFitted(double x, double y, double delta) { return false; }
    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == 266 || key == 267) { turn(key == 266 ? -1 : 1); return true; }
        return super.keyPressed(key, scan, modifiers);
    }
    @Override public void onClose() { if (minecraft != null && minecraft.getConnection() == connection) minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }

    private void buildBodyLines() {
        bodyLines.clear();
        switch (tab) {
            case "about" -> bodyLines.add(I18n.get("hk3gtl.welcome.about"));
            case "health" -> {
                add(I18n.get("hk3gtl.welcome.health_scope"));
                for (String raw : statusLines) {
                    String[] parts = raw.split(":", 3);
                    if (parts.length < 2 || !(parts[1].equals("ok") || parts[1].equals("fail"))) continue;
                    String key = "hk3gtl.welcome.status." + parts[0];
                    String label = I18n.exists(key) ? I18n.get(key) : parts[0];
                    String state = I18n.get(parts[1].equals("ok") ? "hk3gtl.welcome.status_ok" : "hk3gtl.welcome.status_fail");
                    bodyLines.add(label + ": " + state + (parts.length == 3 ? " (" + parts[2] + ")" : ""));
                }
            }
            case "history" -> addRelease(historyVersion());
            case "changelog" -> addRelease(modVersion);
            case "credits" -> {
                add(I18n.get("hk3gtl.welcome.credits_thanks"));
                bodyLines.addAll(CREDITS);
            }
            case "feedback" -> {
                appendApproved("U29");
                add(I18n.get("hk3gtl.welcome.feedback_local"));
                add(I18n.get("hk3gtl.welcome.reopen"));
            }
            default -> throw new IllegalStateException("更新详情分类无效");
        }
    }
    private void addRelease(String version) {
        String key = "hk3gtl.welcome.release." + version.replace('.', '_');
        if (!I18n.exists(key + ".title")) {
            add(I18n.get("hk3gtl.welcome.no_notes", version));
            return;
        }
        add("§6" + I18n.get(key + ".title"));
        for (int i = 1; I18n.exists(key + "." + i); i++) add(I18n.get(key + "." + i));
    }
    private void add(String line) { bodyLines.add(line); bodyLines.add(""); }
    private void appendApproved(String id) {
        var entry = Hk3ApprovedProse.get("update." + id);
        bodyLines.add("§6" + I18n.get(entry.key() + ".title"));
        for (int i = 0; i < entry.lineCount(); i++) bodyLines.add(I18n.get(entry.key() + ".line." + i));
        bodyLines.add("");
    }
}
