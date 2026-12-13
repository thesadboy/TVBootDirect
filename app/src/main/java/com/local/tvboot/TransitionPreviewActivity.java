package com.local.tvboot;

/**
 * Preview-only subclass of DirectBootHomeActivity so users can preview any transition
 * animation or custom image/video even when DirectBootHomeActivity is disabled.
 */
public class TransitionPreviewActivity extends DirectBootStageActivity {

    @Override
    protected boolean isPreviewMode() {
        return true;
    }
}
