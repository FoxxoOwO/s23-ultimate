package com.s23.enhancements.ui;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.s23.enhancements.PausePointPhotos;
import com.s23.enhancements.PausePointPolicy;
import com.s23.enhancements.PausePointUsage;
import com.s23.enhancements.R;

/**
 * Full-screen One UI 9 mindful pause screen shown before opening distracting apps or websites:
 * layered One UI breathing orbs or a rounded Gallery photo card, tabular countdown with breathing
 * cues, intentional session plan pill chips, and thumb-reachable One UI pill buttons.
 */
public final class PausePointActivity extends AppCompatActivity {

    private static final String STATE_VALIDATED = "pp_validated";
    private static final String STATE_TARGET = "pp_target";
    private static final String STATE_ORIGIN = "pp_origin";
    private static final String STATE_NONCE = "pp_nonce";
    private static final String STATE_USER_ID = "pp_user_id";
    private static final String STATE_PREVIEW = "pp_preview";
    private static final String STATE_REMAINING = "pp_remaining";
    private static final String STATE_GRANT_MIN = "pp_grant_min";

    private static final long PROCEED_FALLBACK_FINISH_MS = 250L;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private boolean mValidated;
    private String mTargetPackage;
    private String mOriginPackage;
    private String mNonce;
    private int mUserId;
    private boolean mPreviewMode;
    private int mRemainingSeconds;
    private int mSelectedGrantMinutes;
    private int mLoadGeneration;
    private boolean mFinished;
    private boolean mProceeding;

    private ImageView mAppIconView;
    private TextView mHeaderTitleView;
    private TextView mUsageChip;
    private TextView mMessageView;
    private View mOrbGroup;
    private View mOrbOuter;
    private View mOrbInner;
    private TextView mOrbCountdownView;
    private TextView mOrbCueView;
    private ImageView mPhotoView;
    private View mPhotoPill;
    private TextView mPhotoCountdownView;
    private TextView mPhotoCueView;
    private LinearLayout mPlanRow;
    private TextView mCloseBtn;
    private TextView mProceedBtn;
    private AnimatorSet mBreathAnim;

    private final Runnable mTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (mFinished) return;
            if (mRemainingSeconds > 0) {
                updateCountdownViews();
                mRemainingSeconds--;
                mHandler.postDelayed(this, 1000L);
            } else {
                onCountdownFinished();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pause_point);
        bindViews();

        boolean ok;
        if (savedInstanceState != null && savedInstanceState.getBoolean(STATE_VALIDATED, false)) {
            mValidated = true;
            mTargetPackage = savedInstanceState.getString(STATE_TARGET);
            mOriginPackage = savedInstanceState.getString(STATE_ORIGIN, "com.android.systemui");
            mNonce = savedInstanceState.getString(STATE_NONCE);
            mUserId = savedInstanceState.getInt(STATE_USER_ID, 0);
            mPreviewMode = savedInstanceState.getBoolean(STATE_PREVIEW, false);
            mRemainingSeconds = Math.max(0, savedInstanceState.getInt(STATE_REMAINING, 0));
            mSelectedGrantMinutes = PausePointPolicy.normalizeCooldownMinutes(
                    savedInstanceState.getInt(STATE_GRANT_MIN, PausePointPolicy.DEFAULT_COOLDOWN_MINUTES));
            bindUiFromState();
            ok = true;
        } else {
            ok = consumeAndBindIntent(getIntent());
        }

        if (!ok) {
            finishNoAnim();
            return;
        }
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                closeToHome();
            }
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mValidated && !mFinished) {
            outState.putBoolean(STATE_VALIDATED, true);
            outState.putString(STATE_TARGET, mTargetPackage);
            outState.putString(STATE_ORIGIN, mOriginPackage);
            outState.putString(STATE_NONCE, mNonce);
            outState.putInt(STATE_USER_ID, mUserId);
            outState.putBoolean(STATE_PREVIEW, mPreviewMode);
            outState.putInt(STATE_REMAINING, Math.max(0, mRemainingSeconds));
            outState.putInt(STATE_GRANT_MIN, mSelectedGrantMinutes);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null || mFinished || isFinishing() || isDestroyed()) return;
        // Ignore duplicate re-delivery for the same active pause session so countdown never resets.
        String incomingNonce = intent.getStringExtra(PausePointPolicy.EXTRA_NONCE);
        String incomingTarget = intent.getStringExtra(PausePointPolicy.EXTRA_TARGET_PACKAGE);
        int incomingUser = intent.getIntExtra(PausePointPolicy.EXTRA_USER_ID, 0);
        if (mValidated
                && incomingNonce != null && incomingNonce.equals(mNonce)
                && (incomingTarget == null ? mTargetPackage == null : incomingTarget.equals(mTargetPackage))
                && incomingUser == mUserId) {
            return;
        }
        String origin = validateAndConsumeOrigin(intent);
        if (origin == null) return;
        setIntent(intent);
        stopTimers();
        applyValidatedIntent(intent, origin);
    }

    @Override
    protected void onDestroy() {
        mFinished = true;
        mLoadGeneration++;
        stopTimers();
        if (mPhotoView != null) {
            mPhotoView.setImageDrawable(null);
        }
        super.onDestroy();
    }

    private void bindViews() {
        View root = findViewById(R.id.pause_root);
        final int padL = root.getPaddingLeft();
        final int padT = root.getPaddingTop();
        final int padR = root.getPaddingRight();
        final int padB = root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(padL + sys.left, padT + sys.top, padR + sys.right, padB + sys.bottom);
            return insets;
        });

        mAppIconView = findViewById(R.id.pause_app_icon);
        mHeaderTitleView = findViewById(R.id.pause_title);
        mUsageChip = findViewById(R.id.pause_usage_chip);
        mMessageView = findViewById(R.id.pause_message);
        mOrbGroup = findViewById(R.id.pause_orb_group);
        mOrbOuter = findViewById(R.id.pause_orb_outer);
        mOrbInner = findViewById(R.id.pause_orb_inner);
        mOrbCountdownView = findViewById(R.id.pause_orb_countdown);
        mOrbCueView = findViewById(R.id.pause_orb_cue);
        mPhotoView = findViewById(R.id.pause_photo);
        mPhotoPill = findViewById(R.id.pause_photo_pill);
        mPhotoCountdownView = findViewById(R.id.pause_photo_countdown);
        mPhotoCueView = findViewById(R.id.pause_photo_cue);
        mPlanRow = findViewById(R.id.pause_plan_row);
        mCloseBtn = findViewById(R.id.pause_btn_close);
        mProceedBtn = findViewById(R.id.pause_btn_proceed);

        GradientDrawable outerBg = new GradientDrawable();
        outerBg.setShape(GradientDrawable.OVAL);
        outerBg.setColor(ContextCompat.getColor(this, R.color.oneui_orb_outer));
        mOrbOuter.setBackground(outerBg);

        GradientDrawable innerBg = new GradientDrawable();
        innerBg.setShape(GradientDrawable.OVAL);
        innerBg.setColor(ContextCompat.getColor(this, R.color.oneui_orb_inner));
        mOrbInner.setBackground(innerBg);

        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setCornerRadius(dp(24));
        pillBg.setColor(Color.argb(175, 16, 20, 28));
        mPhotoPill.setBackground(pillBg);

        GradientDrawable usageBg = new GradientDrawable();
        usageBg.setCornerRadius(dp(16));
        usageBg.setColor(ContextCompat.getColor(this, R.color.oneui_chip_bg));
        mUsageChip.setBackground(usageBg);

        mCloseBtn.setOnClickListener(v -> closeToHome());
        mProceedBtn.setOnClickListener(v -> proceedToTarget());
    }

    private void stopTimers() {
        mHandler.removeCallbacksAndMessages(null);
        if (mBreathAnim != null) {
            mBreathAnim.cancel();
            mBreathAnim = null;
        }
    }

    /** Returns the authenticated origin package if valid, or {@code null} if rejected. */
    private String validateAndConsumeOrigin(Intent intent) {
        if (intent == null) return null;
        boolean preview = intent.getBooleanExtra(PausePointPolicy.EXTRA_PREVIEW, false);
        String nonce = intent.getStringExtra(PausePointPolicy.EXTRA_NONCE);
        if (preview) {
            return PausePointPolicy.consumePreviewNonce(nonce) ? "com.android.systemui" : null;
        }
        String target = intent.getStringExtra(PausePointPolicy.EXTRA_TARGET_PACKAGE);
        int userId = intent.getIntExtra(PausePointPolicy.EXTRA_USER_ID, 0);
        if (!PausePointPolicy.canPauseTarget(target)) return null;
        return PausePointPolicy.consumePauseNonceForOrigin(userId, target, nonce);
    }

    private boolean consumeAndBindIntent(Intent intent) {
        String origin = validateAndConsumeOrigin(intent);
        if (origin == null) return false;
        applyValidatedIntent(intent, origin);
        return true;
    }

    private void applyValidatedIntent(Intent intent, String originPackage) {
        mValidated = true;
        mProceeding = false;
        mPreviewMode = intent.getBooleanExtra(PausePointPolicy.EXTRA_PREVIEW, false);
        mTargetPackage = intent.getStringExtra(PausePointPolicy.EXTRA_TARGET_PACKAGE);
        mOriginPackage = originPackage;
        mNonce = intent.getStringExtra(PausePointPolicy.EXTRA_NONCE);
        mUserId = intent.getIntExtra(PausePointPolicy.EXTRA_USER_ID, 0);

        SharedPreferences sp = getSharedPreferences(MainActivity.PREF_NAME, MODE_PRIVATE);
        mRemainingSeconds = PausePointPolicy.normalizeSeconds(
                sp.getInt(PausePointPolicy.PREF_SECONDS, PausePointPolicy.DEFAULT_SECONDS));
        mSelectedGrantMinutes = PausePointPolicy.normalizeCooldownMinutes(
                sp.getInt(PausePointPolicy.PREF_COOLDOWN_MINUTES, PausePointPolicy.DEFAULT_COOLDOWN_MINUTES));
        bindUiFromState();
    }

    private void bindUiFromState() {
        mLoadGeneration++;
        final int gen = mLoadGeneration;

        SharedPreferences sp = getSharedPreferences(MainActivity.PREF_NAME, MODE_PRIVATE);
        int photoMode = PausePointPolicy.normalizePhotoMode(
                sp.getInt(PausePointPolicy.PREF_PHOTO_MODE, PausePointPolicy.PHOTO_MODE_NONE));
        String albumId = sp.getString(PausePointPolicy.PREF_ALBUM_ID, "");
        String personId = sp.getString(PausePointPolicy.PREF_PERSON_ID, "");
        String customMessage = sp.getString(PausePointPolicy.PREF_MESSAGE, "");

        boolean isWeb = PausePointPolicy.isWebTarget(mTargetPackage);
        String label = mPreviewMode
                ? getString(R.string.pause_point_preview_app)
                : (isWeb ? PausePointPolicy.displayTarget(mTargetPackage) : resolveAppLabel(mTargetPackage));
        mHeaderTitleView.setText(getString(R.string.pause_point_screen_title, label));

        Drawable icon;
        if (mPreviewMode) {
            icon = getApplicationInfo().loadIcon(getPackageManager());
        } else if (isWeb) {
            icon = ContextCompat.getDrawable(this, R.drawable.ic_web_globe);
        } else {
            icon = resolveAppIcon(mTargetPackage);
        }
        if (icon != null) {
            mAppIconView.setImageDrawable(icon);
            mAppIconView.setVisibility(View.VISIBLE);
        } else {
            mAppIconView.setVisibility(View.INVISIBLE);
        }

        if (customMessage != null && !customMessage.trim().isEmpty()) {
            mMessageView.setText(customMessage.trim());
        } else {
            mMessageView.setText(isWeb
                    ? R.string.pause_point_default_message_web
                    : R.string.pause_point_default_message);
        }

        rebuildPlanChips();
        if (mRemainingSeconds > 0) {
            mProceedBtn.setEnabled(false);
            mProceedBtn.setAlpha(0.55f);
        } else {
            onCountdownFinished();
        }

        loadUsageBadge(isWeb, gen);
        loadReminderVisual(photoMode, albumId, personId, gen);
        if (mRemainingSeconds > 0) {
            mHandler.post(mTickRunnable);
        }
    }

    private void loadUsageBadge(boolean isWeb, int gen) {
        mUsageChip.setVisibility(View.GONE);
        if (mPreviewMode) {
            String sampleDur = PausePointUsage.formatDuration(this, 42L * 60_000L);
            mUsageChip.setText(getString(R.string.pause_point_usage_app, sampleDur));
            mUsageChip.setVisibility(View.VISIBLE);
            return;
        }
        final String queryPkg = isWeb ? mOriginPackage : mTargetPackage;
        final String browserLabel = isWeb ? resolveAppLabel(mOriginPackage) : "";
        new Thread(() -> {
            long ms = PausePointUsage.queryTodayUsageMs(getApplicationContext(), queryPkg);
            if (ms < 0L) return;
            String dur = PausePointUsage.formatDuration(getApplicationContext(), ms);
            String label = isWeb
                    ? getString(R.string.pause_point_usage_browser, browserLabel, dur)
                    : getString(R.string.pause_point_usage_app, dur);
            mHandler.post(() -> {
                if (mFinished || isDestroyed() || gen != mLoadGeneration) return;
                mUsageChip.setText(label);
                mUsageChip.setVisibility(View.VISIBLE);
            });
        }, "s23enh-pause-usage").start();
    }

    private void loadReminderVisual(int photoMode, String albumId, String personId, int gen) {
        mPhotoView.setImageDrawable(null);
        mPhotoView.setVisibility(View.GONE);
        mPhotoPill.setVisibility(View.GONE);
        mOrbGroup.setVisibility(View.VISIBLE);
        startOrbBreathing();

        if (photoMode == PausePointPolicy.PHOTO_MODE_NONE) return;

        final int maxDim = Math.max(dp(360), 1080);
        new Thread(() -> {
            Bitmap bmp = PausePointPhotos.loadRandomPhoto(
                    getApplicationContext(), photoMode, albumId, personId, maxDim);
            if (bmp == null) return;
            mHandler.post(() -> {
                if (mFinished || isDestroyed() || gen != mLoadGeneration) {
                    bmp.recycle();
                    return;
                }
                mPhotoView.setImageBitmap(bmp);
                mPhotoView.setVisibility(View.VISIBLE);
                mPhotoPill.setVisibility(View.VISIBLE);
                mOrbGroup.setVisibility(View.GONE);
                startPhotoBreathing();
            });
        }, "s23enh-pause-photo").start();
    }

    private void startOrbBreathing() {
        if (mBreathAnim != null) mBreathAnim.cancel();
        ObjectAnimator outer = ObjectAnimator.ofPropertyValuesHolder(
                mOrbOuter,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 0.78f, 1.12f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.78f, 1.12f),
                PropertyValuesHolder.ofFloat(View.ALPHA, 0.65f, 1.0f));
        outer.setDuration(4000L);
        outer.setRepeatCount(ValueAnimator.INFINITE);
        outer.setRepeatMode(ValueAnimator.REVERSE);
        outer.setInterpolator(new AccelerateDecelerateInterpolator());

        ObjectAnimator inner = ObjectAnimator.ofPropertyValuesHolder(
                mOrbInner,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 0.88f, 1.08f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.88f, 1.08f));
        inner.setDuration(4000L);
        inner.setRepeatCount(ValueAnimator.INFINITE);
        inner.setRepeatMode(ValueAnimator.REVERSE);
        inner.setInterpolator(new AccelerateDecelerateInterpolator());

        mBreathAnim = new AnimatorSet();
        mBreathAnim.playTogether(outer, inner);
        mBreathAnim.start();
    }

    private void startPhotoBreathing() {
        if (mBreathAnim != null) mBreathAnim.cancel();
        ObjectAnimator anim = ObjectAnimator.ofPropertyValuesHolder(
                mPhotoView,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1.0f, 1.035f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 1.0f, 1.035f));
        anim.setDuration(4500L);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setRepeatMode(ValueAnimator.REVERSE);
        anim.setInterpolator(new AccelerateDecelerateInterpolator());
        mBreathAnim = new AnimatorSet();
        mBreathAnim.play(anim);
        mBreathAnim.start();
    }

    private void updateCountdownViews() {
        String countText = String.valueOf(mRemainingSeconds);
        int cueRes = (mRemainingSeconds % 8) >= 4
                ? R.string.pause_point_breathe_in
                : R.string.pause_point_breathe_out;
        mOrbCountdownView.setText(countText);
        mOrbCueView.setText(cueRes);
        mPhotoCountdownView.setText(countText);
        mPhotoCueView.setText(cueRes);
        mProceedBtn.setText(getString(R.string.pause_point_wait_btn, mRemainingSeconds));
    }

    private void onCountdownFinished() {
        mOrbCountdownView.setText("\u2713");
        mOrbCueView.setText(R.string.pause_point_ready_cue);
        mPhotoCountdownView.setText("\u2713");
        mPhotoCueView.setText(R.string.pause_point_ready_cue);
        mProceedBtn.setText(R.string.pause_point_open_anyway);
        mProceedBtn.setEnabled(true);
        mProceedBtn.setAlpha(1.0f);
    }

    private void rebuildPlanChips() {
        mPlanRow.removeAllViews();
        int accent = ContextCompat.getColor(this, R.color.oneui_accent);
        int chipBgColor = ContextCompat.getColor(this, R.color.oneui_chip_bg);
        int primaryText = mHeaderTitleView.getCurrentTextColor();
        for (int min : PausePointPolicy.COOLDOWN_OPTIONS) {
            TextView chip = new TextView(this);
            chip.setText(min == 0
                    ? getString(R.string.pause_point_plan_once)
                    : getString(R.string.pause_point_plan_min, min));
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            chip.setPadding(dp(13), dp(9), dp(13), dp(9));
            chip.setGravity(Gravity.CENTER);
            boolean selected = (min == mSelectedGrantMinutes);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(20));
            bg.setColor(selected ? accent : chipBgColor);
            chip.setBackground(bg);
            chip.setTextColor(selected ? Color.WHITE : primaryText);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(dp(3), 0, dp(3), 0);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                mSelectedGrantMinutes = min;
                rebuildPlanChips();
            });
            mPlanRow.addView(chip);
        }
    }

    private void proceedToTarget() {
        if (mProceeding || mFinished) return;
        if (mPreviewMode) {
            finishNoAnim();
            return;
        }
        mProceeding = true;
        mProceedBtn.setEnabled(false);
        Intent done = new Intent(PausePointPolicy.ACTION_PROCEED);
        done.setPackage(mOriginPackage);
        done.addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
        done.putExtra(PausePointPolicy.EXTRA_TARGET_PACKAGE, mTargetPackage);
        done.putExtra(PausePointPolicy.EXTRA_NONCE, mNonce);
        done.putExtra(PausePointPolicy.EXTRA_USER_ID, mUserId);
        done.putExtra(PausePointPolicy.EXTRA_GRANT_MINUTES, mSelectedGrantMinutes);

        try {
            sendOrderedBroadcast(done, null, new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (!mFinished) finishNoAnim();
                }
            }, mHandler, 0, null, null);
        } catch (Throwable ignored) {
            try {
                sendBroadcast(done);
            } catch (Throwable ignored2) {
            }
        }
        mHandler.postDelayed(() -> {
            if (!mFinished) finishNoAnim();
        }, PROCEED_FALLBACK_FINISH_MS);
    }

    private void closeToHome() {
        if (!mPreviewMode) {
            try {
                Intent cancel = new Intent(PausePointPolicy.ACTION_CLOSE);
                cancel.setPackage(mOriginPackage);
                cancel.addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
                cancel.putExtra(PausePointPolicy.EXTRA_TARGET_PACKAGE, mTargetPackage);
                cancel.putExtra(PausePointPolicy.EXTRA_NONCE, mNonce);
                cancel.putExtra(PausePointPolicy.EXTRA_USER_ID, mUserId);
                sendBroadcast(cancel);
            } catch (Throwable ignored) {
            }
            try {
                Intent home = new Intent(Intent.ACTION_MAIN);
                home.addCategory(Intent.CATEGORY_HOME);
                home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(home);
            } catch (Throwable ignored) {
            }
        }
        finishNoAnim();
    }

    private void finishNoAnim() {
        mFinished = true;
        stopTimers();
        finish();
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0);
        } else {
            @SuppressWarnings("deprecation")
            Runnable unused = null;
            overridePendingTransition(0, 0);
        }
    }

    private String resolveAppLabel(String pkg) {
        if (pkg == null) return "";
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence lbl = pm.getApplicationLabel(ai);
            return lbl != null ? lbl.toString() : pkg;
        } catch (Throwable ignored) {
            return pkg;
        }
    }

    private Drawable resolveAppIcon(String pkg) {
        if (pkg == null) return null;
        try {
            return getPackageManager().getApplicationIcon(pkg);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }
}
