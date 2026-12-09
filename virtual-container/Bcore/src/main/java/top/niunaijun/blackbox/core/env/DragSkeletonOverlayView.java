package top.niunaijun.blackbox.core.env;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.DisplayMetrics;
import android.view.View;

/**
 * Full-screen coordinate-aligned skeleton preview overlay shown while dragging resize
 * or position handles so users can see the exact drop bounds and position in real time.
 */
public final class DragSkeletonOverlayView extends View {
    private final Paint scrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint skeletonBlockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF cardRect = new RectF();
    private final RectF tempRect = new RectF();
    private final int[] locationOnScreen = new int[2];

    private boolean active = false;
    private String previewRatioId = WorkspaceOverlayState.RATIO_ONE_THIRD;
    private String previewSideId = WorkspaceOverlayState.SIDE_LEFT;
    private String previewLabel = "";

    public DragSkeletonOverlayView(Context context) {
        super(context);
        setClickable(false);
        setFocusable(false);
        setVisibility(GONE);

        float density = context.getResources().getDisplayMetrics().density;

        scrimPaint.setColor(Color.parseColor("#55020617"));
        scrimPaint.setStyle(Paint.Style.FILL);

        fillPaint.setColor(Color.parseColor("#CC1E293B"));
        fillPaint.setStyle(Paint.Style.FILL);

        borderPaint.setColor(Color.parseColor("#FF3B82F6"));
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(Math.max(2f, 2.5f * density));

        badgeTextPaint.setColor(Color.WHITE);
        badgeTextPaint.setTextSize(20f * density);
        badgeTextPaint.setFakeBoldText(true);
        badgeTextPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void showPreview(String ratioId, String sideId, String label) {
        this.active = true;
        this.previewRatioId = ratioId != null ? ratioId : WorkspaceOverlayState.RATIO_ONE_THIRD;
        this.previewSideId = sideId != null ? sideId : WorkspaceOverlayState.SIDE_LEFT;
        this.previewLabel = label != null ? label : "";
        setVisibility(VISIBLE);
        bringToFront();
        invalidate();
    }

    public void hidePreview() {
        if (!active && getVisibility() == GONE) {
            return;
        }
        this.active = false;
        setVisibility(GONE);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!active || getWidth() <= 0 || getHeight() <= 0) {
            return;
        }

        int screenWidth = resolveScreenWidthPx();
        if (screenWidth <= 0) {
            return;
        }

        getLocationOnScreen(locationOnScreen);
        int windowLeft = locationOnScreen[0];
        int[] range = WorkspaceOverlayState.computePreviewRangePx(previewRatioId, previewSideId, screenWidth);

        float density = getResources().getDisplayMetrics().density;
        float inset = 10f * density;
        float radius = 16f * density;

        // Subtle scrim across the entire screen
        canvas.drawRect(0f, 0f, getWidth(), getHeight(), scrimPaint);

        // Convert global screen X range into this window's local coordinates
        float localLeft = range[0] - windowLeft + inset;
        float localRight = range[1] - windowLeft - inset;
        float localTop = inset;
        float localBottom = getHeight() - inset;

        if (localRight <= 0f || localLeft >= getWidth()) {
            return;
        }

        cardRect.set(localLeft, localTop, localRight, localBottom);
        canvas.drawRoundRect(cardRect, radius, radius, fillPaint);
        canvas.drawRoundRect(cardRect, radius, radius, borderPaint);

        if (!previewLabel.isEmpty()) {
            float centerX = cardRect.centerX();
            float centerY = cardRect.centerY();
            Paint.FontMetrics fm = badgeTextPaint.getFontMetrics();
            float baseline = centerY - (fm.ascent + fm.descent) / 2f;
            canvas.drawText(previewLabel, centerX, baseline, badgeTextPaint);
        }
    }

    private int resolveScreenWidthPx() {
        Context ctx = getContext();
        if (ctx instanceof Activity) {
            DisplayMetrics dm = new DisplayMetrics();
            ((Activity) ctx).getWindowManager().getDefaultDisplay().getRealMetrics(dm);
            return dm.widthPixels;
        }
        return getResources().getDisplayMetrics().widthPixels;
    }
}
