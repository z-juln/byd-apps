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
 * Drop-target preview (落位预览).
 *
 * When [drawInScreenCoordinates] is true (task-level host overlay), the card uses
 * absolute screen X ranges so a 1/3→2/3 expand is fully visible.
 * When false (legacy in-pane), drawing is clipped to this view's bounds.
 */
public final class DragSkeletonOverlayView extends View {
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF cardRect = new RectF();
    private final int[] locationOnScreen = new int[2];

    private boolean active = false;
    private boolean drawInScreenCoordinates = false;
    /** When true (system overlay), keep card flush to target range — no side inset gap. */
    private boolean flushToTargetRange = false;
    private String previewRatioId = WorkspaceOverlayState.RATIO_ONE_THIRD;
    private String previewSideId = WorkspaceOverlayState.SIDE_LEFT;
    private String previewLabel = "";

    public DragSkeletonOverlayView(Context context) {
        super(context);
        setClickable(false);
        setFocusable(false);
        setVisibility(GONE);

        float density = context.getResources().getDisplayMetrics().density;

        fillPaint.setColor(Color.parseColor("#FF1E293B"));
        fillPaint.setStyle(Paint.Style.FILL);

        borderPaint.setColor(Color.parseColor("#FF3B82F6"));
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(Math.max(2f, 2.5f * density));

        badgeTextPaint.setColor(Color.WHITE);
        badgeTextPaint.setTextSize(20f * density);
        badgeTextPaint.setFakeBoldText(true);
        badgeTextPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setDrawInScreenCoordinates(boolean enabled) {
        this.drawInScreenCoordinates = enabled;
    }

    public void setFlushToTargetRange(boolean enabled) {
        this.flushToTargetRange = enabled;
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
        // Overlay: tiny edge inset so the full left border stays visible next to the seam.
        float edgeInset = flushToTargetRange ? (2f * density) : (10f * density);
        float vertInset = flushToTargetRange ? (6f * density) : (10f * density);
        float radius = flushToTargetRange ? (12f * density) : (16f * density);

        float localLeft;
        float localRight;
        localLeft = range[0] - windowLeft + edgeInset;
        localRight = range[1] - windowLeft - edgeInset;
        if (!drawInScreenCoordinates) {
            localLeft = Math.max(edgeInset, localLeft);
            localRight = Math.min(getWidth() - edgeInset, localRight);
            if (localRight - localLeft < 24f * density) {
                localLeft = edgeInset;
                localRight = getWidth() - edgeInset;
            }
        }

        float localTop = vertInset;
        float localBottom = getHeight() - vertInset;

        if (localRight <= 0 || localLeft >= getWidth() || localRight <= localLeft) {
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
