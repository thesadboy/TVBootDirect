package com.local.tvboot;

/**
 * Preview-only subclass of DirectBootStageActivity so users can preview any built-in
 * transition animation and custom status label directly from settings.
 */
public class TransitionPreviewActivity extends DirectBootStageActivity {

    @Override
    protected boolean isPreviewMode() {
        return true;
    }
}
