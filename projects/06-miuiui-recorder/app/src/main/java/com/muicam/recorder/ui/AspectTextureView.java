package com.miuicam.recorder.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.TextureView;

/**
 * 预览用 TextureView。
 *
 * <h3>P0 改版说明（原来是 16:9 等比条，现在铺满）</h3>
 *
 * 旧版按内容宽高比自测量高度（竖屏下 = 屏宽×9/16 ≈ 606px），
 * 预览只占屏高 25.9%，上下 1734px 黑边。这在"能看见画面"的意义上没错，
 * 但完全不是相机的样子 —— 相机取景器应该铺满。
 *
 * <p>现在这个 View 就是全屏（MATCH_PARENT），**比例与裁剪交给 GL**：
 * {@code PreviewGlPipeline.centerCropViewport()} 用 {@code glViewport}
 * 算出覆盖全屏所需的绘制矩形，超出部分由 GPU 裁掉。
 *
 * <p>为什么不在 View 层做缩放矩阵（旧版试过，预览全黑）：
 * GL 输出到的是 {@code Surface(TextureView)}，它的 buffer 尺寸跟随 View 尺寸，
 * 不是相机源尺寸。在 View 坐标系里做变换的前提从一开始就不成立。
 * 裁剪必须在 GL 里做，因为只有 GL 知道源的比例。
 *
 * <p>{@link #setSourceSize} 保留仅为兼容调用方，不再影响布局。
 */
public class AspectTextureView extends TextureView {

    public AspectTextureView(Context c) {
        super(c);
    }

    public AspectTextureView(Context c, AttributeSet a) {
        super(c, a);
    }

    /**
     * 记录相机源尺寸。不再参与测量 —— 比例由 GL 的 center-crop 处理。
     *
     * @param w 相机输出宽（像素）
     * @param h 相机输出高（像素）
     */
    public void setSourceSize(int w, int h) {
        // no-op by design: see class doc
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        // 铺满可用空间。父容器给的是 MATCH_PARENT，所以这里直接取建议尺寸。
        int width = MeasureSpec.getSize(widthSpec);
        int height = MeasureSpec.getSize(heightSpec);
        if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED || width <= 0) {
            width = getSuggestedMinimumWidth();
        }
        if (MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED || height <= 0) {
            height = getSuggestedMinimumHeight();
        }
        setMeasuredDimension(width, height);
    }
}