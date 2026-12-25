package top.morenrx.quartz_flower_helper.gui;

import auviotre.enigmatic.addon.client.screens.ArtificialFlowerScreen;
import auviotre.enigmatic.addon.contents.items.ArtificialFlower;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import top.morenrx.quartz_flower_helper.config.AutoRollConfig;
import top.morenrx.quartz_flower_helper.config.TargetCriteria;
import top.morenrx.quartz_flower_helper.controller.AutoRollManager;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class AttributeConfigPanel extends AbstractConfigPanel {
    private enum RangeState {
        VALID,
        CREATIVE_ONLY_WARN,
        ERROR
    }

    private record RangeValidation(RangeState state, Component message) {
    }

    private FilterableAttributeList attributeList;
    private EditBox minPercentBox;
    private EditBox maxPercentBox;
    private int maxAttrLimit = 16;
    private int dashX;
    private int pctX;
    private int effX;
    private int effHitWidth = 0;

    public AttributeConfigPanel(ArtificialFlowerScreen parent) {
        super(parent);
    }

    private boolean isClientCreative() {
        return minecraft.player != null && minecraft.player.isCreative();
    }

    @Override
    protected void initCustomWidgets() {
        TargetCriteria criteria = AutoRollManager.INSTANCE.getCriteria();

        // Mod filter button spans full width (208) in attribute mode
        modFilterBtn = new FlatButton(x + 6, y + 22, 208, 15, Component.literal(""), b -> toggleModDropdown());

        int attrListTop = y + 58;
        int attrListBottom = y + 196;
        attributeList = new FilterableAttributeList(minecraft, width - 12, attrListBottom - attrListTop, attrListTop, attrListBottom, 14);
        attributeList.setLeftPos(x + 6);
        attributeList.setModFilter(AutoRollConfig.getInstance().selectedMods);

        maxAttrLimit = ArtificialFlower.randomAttributeMaxModifier.getValue().asPercentage();

        int rangeLabelW = font.width(Component.translatable("quartz_flower_helper.gui.range_label"));
        int minBoxW = 28;
        int maxBoxW = 28;
        int minBoxX = Math.max(x + 32, x + 6 + rangeLabelW + 3);
        dashX = minBoxX + minBoxW + 3;
        int maxBoxX = dashX + 8;
        pctX = maxBoxX + maxBoxW + 3;
        effX = pctX + 9;

        // Decimal input is useful for ranges such as -1.5%~2.25%.
        minPercentBox = new EditBox(font, minBoxX, y + 202, minBoxW, 11, Component.literal("Min%"));
        minPercentBox.setValue(formatPercent(criteria.getMinAttrPercent()));
        minPercentBox.setFilter(s -> s.matches("-?\\d*(\\.\\d*)?"));
        minPercentBox.setResponder(s -> {
            Double value = parsePercent(s);
            if (value != null) {
                criteria.setMinAttrPercent(value);
                AutoRollConfig.requestSave();
            }
        });

        maxPercentBox = new EditBox(font, maxBoxX, y + 202, maxBoxW, 11, Component.literal("Max%"));
        maxPercentBox.setValue(formatPercent(criteria.getMaxAttrPercent()));
        maxPercentBox.setFilter(s -> s.matches("-?\\d*(\\.\\d*)?"));
        maxPercentBox.setResponder(s -> {
            Double value = parsePercent(s);
            if (value != null) {
                criteria.setMaxAttrPercent(value);
                AutoRollConfig.requestSave();
            }
        });
    }

    public List<ResourceLocation> getAllAttributes() {
        return attributeList != null ? attributeList.getAllAttributes() : List.of();
    }

    @Override
    protected Component getTitle() {
        return Component.translatable("quartz_flower_helper.title.attribute");
    }

    @Override
    protected int getDropdownBottom() {
        return y + 196;
    }

    @Override
    protected Map<String, Integer> collectDetectedModCounts() {
        return FilterableAttributeList.collectAvailableModCounts();
    }

    @Override
    protected int getSelectedCount() {
        return attributeList != null ? attributeList.getSelectedCount() : 0;
    }

    public String getMinPercentText() {
        return minPercentBox != null ? minPercentBox.getValue() : "";
    }

    public String getMaxPercentText() {
        return maxPercentBox != null ? maxPercentBox.getValue() : "";
    }

    public void restoreRangeText(String minText, String maxText) {
        if (minPercentBox != null && minText != null) {
            minPercentBox.setValue(minText);
        }
        if (maxPercentBox != null && maxText != null) {
            maxPercentBox.setValue(maxText);
        }
    }

    @Override
    public void open() {
        maxAttrLimit = ArtificialFlower.randomAttributeMaxModifier.getValue().asPercentage();
        super.open();
        if (attributeList != null) {
            attributeList.reloadPool();
            attributeList.setModFilter(AutoRollConfig.getInstance().selectedMods);
            attributeList.setFilter("");
        }
        updateClearButtonState();
    }

    private void normalizeRangeBoxes() {
        TargetCriteria criteria = AutoRollManager.INSTANCE.getCriteria();
        double minVal = criteria.getMinAttrPercent();
        double maxVal = criteria.getMaxAttrPercent();
        if (minPercentBox != null) {
            Double parsed = parsePercent(minPercentBox.getValue());
            minVal = parsed != null ? parsed : 0.0;
        }
        if (maxPercentBox != null) {
            Double parsed = parsePercent(maxPercentBox.getValue());
            maxVal = parsed != null ? parsed : 0.0;
        }
        if (minVal > maxVal) {
            double tmp = minVal;
            minVal = maxVal;
            maxVal = tmp;
        }
        criteria.setMinAttrPercent(minVal);
        criteria.setMaxAttrPercent(maxVal);
        if (minPercentBox != null) {
            minPercentBox.setValue(formatPercent(minVal));
        }
        if (maxPercentBox != null) {
            maxPercentBox.setValue(formatPercent(maxVal));
        }
    }

    @Override
    public void close() {
        if (!this.visible) return;
        normalizeRangeBoxes();
        super.close();
    }

    @Override
    protected void onConfirmFocusedBox() {
        if (isCustomBoxFocused()) {
            normalizeRangeBoxes();
            AutoRollConfig.requestSave();
        }
        clearFocus();
    }

    @Override
    protected boolean handleTabKey(boolean reverse) {
        int current = searchBox.isFocused() ? 0 : (minPercentBox.isFocused() ? 1 : (maxPercentBox.isFocused() ? 2 : -1));
        int next = (current == -1) ? (reverse ? 2 : 0) : (current + (reverse ? 2 : 1)) % 3;
        clearFocus();
        if (next == 0) {
            focusAndSelectAll(searchBox);
        } else if (next == 1) {
            focusAndSelectAll(minPercentBox);
        } else {
            focusAndSelectAll(maxPercentBox);
        }
        return true;
    }

    private RangeValidation validateCurrentRange() {
        Double minVal = parsePercent(minPercentBox != null ? minPercentBox.getValue() : null);
        Double maxVal = parsePercent(maxPercentBox != null ? maxPercentBox.getValue() : null);
        if (minVal == null || maxVal == null) {
            return new RangeValidation(RangeState.ERROR,
                    Component.translatable("quartz_flower_helper.tooltip.range_err_incomplete").withStyle(ChatFormatting.RED));
        }
        double low = Math.min(minVal, maxVal);
        double high = Math.max(minVal, maxVal);
        boolean creative = isClientCreative();

        if (Math.abs(low) > 100000.0 || Math.abs(high) > 100000.0) {
            return new RangeValidation(RangeState.ERROR,
                    Component.translatable("quartz_flower_helper.msg.invalid_range").withStyle(ChatFormatting.RED));
        }
        if (low == 0.0 && high == 0.0) {
            return new RangeValidation(RangeState.ERROR,
                    Component.translatable("quartz_flower_helper.msg.invalid_zero_range").withStyle(ChatFormatting.RED));
        }
        if (maxAttrLimit > 0 && (low < -maxAttrLimit || high > maxAttrLimit)) {
            if (creative) {
                return new RangeValidation(RangeState.CREATIVE_ONLY_WARN,
                        Component.translatable("quartz_flower_helper.tooltip.range_creative_only", maxAttrLimit).withStyle(ChatFormatting.GOLD));
            }
            return new RangeValidation(RangeState.ERROR,
                    Component.translatable("quartz_flower_helper.msg.range_out_of_bounds", maxAttrLimit).withStyle(ChatFormatting.RED));
        }

        int minInt = (int) Math.ceil(low);
        int maxInt = (int) Math.floor(high);
        if (minInt == 0 && maxInt == 0) {
            if (creative) {
                return new RangeValidation(RangeState.CREATIVE_ONLY_WARN,
                        Component.translatable("quartz_flower_helper.tooltip.range_creative_decimal").withStyle(ChatFormatting.GOLD));
            }
            return new RangeValidation(RangeState.ERROR,
                    Component.translatable("quartz_flower_helper.msg.invalid_zero_range").withStyle(ChatFormatting.RED));
        }
        if (minInt > maxInt) {
            if (creative) {
                return new RangeValidation(RangeState.CREATIVE_ONLY_WARN,
                        Component.translatable("quartz_flower_helper.tooltip.range_creative_decimal").withStyle(ChatFormatting.GOLD));
            }
            return new RangeValidation(RangeState.ERROR,
                    Component.translatable("quartz_flower_helper.msg.invalid_no_integer_in_range",
                            formatPercent(low), formatPercent(high)).withStyle(ChatFormatting.RED));
        }
        return new RangeValidation(RangeState.VALID, null);
    }

    private boolean isHoveringEffectiveRange(double mouseX, double mouseY) {
        return effHitWidth > 0
                && mouseX >= effX - 1
                && mouseX <= effX + effHitWidth + 1
                && mouseY >= y + 201
                && mouseY <= y + 213;
    }

    private boolean adjustRangeBox(EditBox box, boolean isMin, double delta) {
        if (delta == 0.0 || box == null) return false;
        TargetCriteria criteria = AutoRollManager.INSTANCE.getCriteria();
        Double parsed = parsePercent(box.getValue());
        double current = parsed != null ? parsed : (isMin ? criteria.getMinAttrPercent() : criteria.getMaxAttrPercent());
        double step = Screen.hasShiftDown() ? 5.0 : 1.0;
        double next = current + (delta > 0 ? step : -step);
        double bound = isClientCreative() ? 100000.0 : (maxAttrLimit > 0 ? maxAttrLimit : 100.0);
        next = Math.max(-bound, Math.min(bound, next));
        next = Math.round(next * 10000.0) / 10000.0;
        box.setValue(formatPercent(next));
        return true;
    }

    private static Double parsePercent(String text) {
        if (text == null) return null;
        String value = text.trim();
        if (value.isEmpty() || value.equals("-") || value.equals(".") || value.equals("-.")) {
            return null;
        }
        try {
            double parsed = Double.parseDouble(value);
            return Double.isFinite(parsed) ? parsed : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String formatPercent(double value) {
        DecimalFormat format = new DecimalFormat("0.####", DecimalFormatSymbols.getInstance(Locale.ROOT));
        format.setGroupingUsed(false);
        return format.format(value);
    }

    @Override
    protected void renderBody(GuiGraphics graphics, int mouseX, int mouseY, float partialTicks) {
        // Attribute list
        attributeList.render(graphics, mouseX, mouseY, partialTicks);

        // Live validation feedback on range inputs
        RangeValidation validation = validateCurrentRange();
        int boxTextColor = switch (validation.state()) {
            case ERROR -> 0xFFFF5555;
            case CREATIVE_ONLY_WARN -> 0xFFFFCC44;
            case VALID -> EditBox.DEFAULT_TEXT_COLOR;
        };
        minPercentBox.setTextColor(boxTextColor);
        maxPercentBox.setTextColor(boxTextColor);

        // Range row
        graphics.drawString(font, Component.translatable("quartz_flower_helper.gui.range_label"), x + 6, y + 203, 0xFFAAAAAA, false);
        minPercentBox.render(graphics, mouseX, mouseY, partialTicks);
        graphics.drawString(font, "-", dashX, y + 203, 0xFFAAAAAA, false);
        maxPercentBox.render(graphics, mouseX, mouseY, partialTicks);
        graphics.drawString(font, "%", pctX, y + 203, 0xFFAAAAAA, false);

        if (validation.state() != RangeState.VALID) {
            int outlineColor = validation.state() == RangeState.ERROR ? 0xFFFF5555 : 0xFFFFAA00;
            graphics.renderOutline(minPercentBox.getX() - 1, minPercentBox.getY() - 1, minPercentBox.getWidth() + 2, minPercentBox.getHeight() + 2, outlineColor);
            graphics.renderOutline(maxPercentBox.getX() - 1, maxPercentBox.getY() - 1, maxPercentBox.getWidth() + 2, maxPercentBox.getHeight() + 2, outlineColor);
        }

        String effText = Component.translatable("quartz_flower_helper.gui.effective_range", maxAttrLimit).getString();
        int maxEffW = (x + width - 6) - effX;
        int effW = font.width(effText);
        effHitWidth = maxEffW > 0 ? Math.min(effW, maxEffW) : 0;
        boolean hoverEff = !isModDropdownOpen && isHoveringEffectiveRange(mouseX, mouseY);
        int effColor = hoverEff ? 0xFFFFCC55 : 0xFF888888;
        if (effW > maxEffW && maxEffW > 0) {
            float effScale = (float) maxEffW / (float) effW;
            graphics.pose().pushPose();
            graphics.pose().translate(effX, y + 203 + (8.0F * (1.0F - effScale)) / 2.0F, 0.0F);
            graphics.pose().scale(effScale, effScale, 1.0F);
            graphics.drawString(font, effText, 0, 0, effColor, false);
            graphics.pose().popPose();
        } else {
            graphics.drawString(font, effText, effX, y + 203, effColor, false);
        }
    }

    @Override
    protected void renderTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        if (isHoveringEffectiveRange(mouseX, mouseY)) {
            List<Component> tips = new ArrayList<>();
            tips.add(Component.translatable("quartz_flower_helper.tooltip.range_quick_reset", maxAttrLimit).withStyle(ChatFormatting.YELLOW));
            tips.add(Component.translatable("quartz_flower_helper.tooltip.range_quick_max", maxAttrLimit, maxAttrLimit).withStyle(ChatFormatting.GRAY));
            graphics.renderComponentTooltip(font, tips, mouseX, mouseY);
            return;
        }
        if (minPercentBox.isMouseOver(mouseX, mouseY) || maxPercentBox.isMouseOver(mouseX, mouseY)) {
            RangeValidation validation = validateCurrentRange();
            List<Component> tips = new ArrayList<>();
            if (validation.state() != RangeState.VALID && validation.message() != null) {
                tips.add(validation.message());
            }
            tips.add(Component.translatable("quartz_flower_helper.tooltip.range_wheel_hint").withStyle(ChatFormatting.GRAY));
            graphics.renderComponentTooltip(font, tips, mouseX, mouseY);
            return;
        }
        attributeList.renderHoverTooltip(graphics, mouseX, mouseY);
    }

    @Override
    protected void onSearchChanged(String query) {
        attributeList.setFilter(query);
    }

    @Override
    protected void onModFilterChanged(Set<String> selectedMods) {
        attributeList.setModFilter(selectedMods);
    }

    @Override
    protected void onClearSelected() {
        attributeList.clearSelection();
    }

    @Override
    protected boolean isCustomBoxFocused() {
        return minPercentBox.isFocused() || maxPercentBox.isFocused();
    }

    @Override
    protected void clearCustomFocus() {
        minPercentBox.setFocused(false);
        maxPercentBox.setFocused(false);
    }

    @Override
    protected void resetListInertia() {
        super.resetListInertia();
        if (attributeList != null) {
            attributeList.resetInertia();
        }
    }

    @Override
    protected boolean bodyMouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && isHoveringEffectiveRange(mouseX, mouseY)) {
            double newMin = Screen.hasShiftDown() ? maxAttrLimit : 1.0;
            double newMax = maxAttrLimit;
            TargetCriteria criteria = AutoRollManager.INSTANCE.getCriteria();
            criteria.setMinAttrPercent(newMin);
            criteria.setMaxAttrPercent(newMax);
            minPercentBox.setValue(formatPercent(newMin));
            maxPercentBox.setValue(formatPercent(newMax));
            AutoRollConfig.requestSave();
            clearFocus();
            playButtonClickSound();
            return true;
        }

        boolean clickedMin = minPercentBox.isMouseOver(mouseX, mouseY);
        minPercentBox.setFocused(clickedMin);
        if (clickedMin) {
            minPercentBox.mouseClicked(mouseX, mouseY, button);
            searchBox.setFocused(false);
            maxPercentBox.setFocused(false);
            return true;
        }

        boolean clickedMax = maxPercentBox.isMouseOver(mouseX, mouseY);
        maxPercentBox.setFocused(clickedMax);
        if (clickedMax) {
            maxPercentBox.mouseClicked(mouseX, mouseY, button);
            searchBox.setFocused(false);
            minPercentBox.setFocused(false);
            return true;
        }

        if (attributeList.mouseClicked(mouseX, mouseY, button)) {
            clearFocus();
            return true;
        }

        return false;
    }

    @Override
    protected boolean customMouseReleased(double mouseX, double mouseY, int button) {
        attributeList.mouseReleased(mouseX, mouseY, button);
        return true;
    }

    @Override
    protected boolean customMouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        return attributeList.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    protected boolean customMouseScrolled(double mouseX, double mouseY, double delta) {
        if (minPercentBox.isMouseOver(mouseX, mouseY)) {
            return adjustRangeBox(minPercentBox, true, delta);
        }
        if (maxPercentBox.isMouseOver(mouseX, mouseY)) {
            return adjustRangeBox(maxPercentBox, false, delta);
        }
        return attributeList.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    protected boolean customKeyPressed(int keyCode, int scanCode, int modifiers) {
        if (minPercentBox.isFocused() && minPercentBox.keyPressed(keyCode, scanCode, modifiers)) return true;
        return maxPercentBox.isFocused() && maxPercentBox.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    protected boolean customCharTyped(char codePoint, int modifiers) {
        if (minPercentBox.isFocused() && minPercentBox.charTyped(codePoint, modifiers)) return true;
        return maxPercentBox.isFocused() && maxPercentBox.charTyped(codePoint, modifiers);
    }
}
