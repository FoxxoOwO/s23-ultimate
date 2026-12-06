package com.s23.enhancements.ui.oneui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.TypedValue;

import androidx.appcompat.content.res.AppCompatResources;

/**
 * Builds Samsung One UI 7 Settings-style circular colored category icons.
 */
public final class OneUiCategoryIcon {

    public static final int BLUE = 0xFF387AFF;
    public static final int INDIGO = 0xFF5D6BFF;
    public static final int PURPLE = 0xFF7B5CFA;
    public static final int VIOLET = PURPLE;
    public static final int ORANGE = 0xFFFF6D2D;
    public static final int LIME = 0xFF8BC34A;
    public static final int GREEN = 0xFF34C759;
    public static final int PINK = 0xFFE6497A;
    public static final int CORAL = PINK;
    public static final int SKY = 0xFF2B8CFF;
    public static final int AMBER = 0xFFF5A623;
    public static final int TEAL = 0xFF2496E6;
    public static final int ROYAL = INDIGO;
    public static final int SLATE = 0xFF6878B8;

    private OneUiCategoryIcon() {
    }

    public static Drawable create(Context ctx, int iconRes, int backgroundColor) {
        Drawable inner = AppCompatResources.getDrawable(ctx, iconRes);
        if (inner == null) return null;
        inner = inner.mutate();
        inner.setTintList(ColorStateList.valueOf(Color.WHITE));

        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(backgroundColor);

        LayerDrawable layers = new LayerDrawable(new Drawable[]{bg, inner});
        int box = dp(ctx, 28);
        int inset = dp(ctx, 6);
        layers.setLayerSize(0, box, box);
        layers.setLayerSize(1, box - 2 * inset, box - 2 * inset);
        layers.setLayerInset(1, inset, inset, inset, inset);
        return layers;
    }

    private static int dp(Context ctx, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }
}
