package com.s23.enhancements.ui;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.s23.enhancements.AppLockPolicy;
import com.s23.enhancements.R;
import com.s23.enhancements.SettingsMirror;

/**
 * Lock-screen activity shown by {@link com.s23.enhancements.AppLockHook} over locked apps.
 * Authenticates the user via Android's framework {@link BiometricPrompt} (biometrics + PIN/pattern/password).
 */
public final class AppLockActivity extends AppCompatActivity {

    public static final int AUTHENTICATORS =
            BiometricManager.Authenticators.BIOMETRIC_STRONG
                    | BiometricManager.Authenticators.BIOMETRIC_WEAK
                    | BiometricManager.Authenticators.DEVICE_CREDENTIAL;

    private String mTargetPackage;
    private String mNonce;
    private int mUserId;
    private boolean mRemoveLockMode;
    private String mAppLabel;
    private boolean mPromptActive;
    private boolean mAuthenticated;
    private int mPromptGeneration;
    private Runnable mPendingFinishRunnable;
    private CancellationSignal mCancelSignal;

    private ImageView mIconView;
    private TextView mTitleView;
    private TextView mSubtitleView;

    public static boolean canAuthenticateDevice(Context ctx) {
        if (ctx == null) return false;
        BiometricManager bm = ctx.getSystemService(BiometricManager.class);
        return bm != null && bm.canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS;
    }

    public static CancellationSignal showBiometricPrompt(
            Context ctx,
            CharSequence title,
            CharSequence subtitle,
            BiometricPrompt.AuthenticationCallback callback) {
        CancellationSignal cancel = new CancellationSignal();
        BiometricPrompt prompt = new BiometricPrompt.Builder(ctx)
                .setTitle(title)
                .setSubtitle(subtitle)
                .setAllowedAuthenticators(AUTHENTICATORS)
                .build();
        prompt.authenticate(cancel, ctx.getMainExecutor(), callback);
        return cancel;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);

        buildUi();
        readExtras(getIntent());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (mRemoveLockMode) {
                    finishNoAnim();
                } else {
                    cancelToHome();
                }
            }
        });
    }

    private void clearPendingFinish() {
        if (mTitleView != null && mPendingFinishRunnable != null) {
            mTitleView.removeCallbacks(mPendingFinishRunnable);
            mPendingFinishRunnable = null;
        }
    }

    private void finishNoAnim() {
        clearPendingFinish();
        finish();
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0);
        } else {
            @SuppressWarnings("deprecation")
            Runnable unused = null;
            overridePendingTransition(0, 0);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null) return;
        boolean incomingRemove = intent.getBooleanExtra(AppLockPolicy.EXTRA_REMOVE_LOCK, false);
        String incomingPkg = intent.getStringExtra(AppLockPolicy.EXTRA_TARGET_PACKAGE);
        String incomingNonce = intent.getStringExtra(AppLockPolicy.EXTRA_NONCE);
        int incomingUserId = intent.getIntExtra(AppLockPolicy.EXTRA_USER_ID, 0);
        // Validate any incoming intent BEFORE modifying state so third-party apps cannot
        // interrupt or replace an active lock prompt.
        boolean validRemove = false;
        boolean validLock = false;
        if (incomingRemove) {
            validRemove = AppLockPolicy.consumeRemoveNonce(incomingPkg, incomingNonce);
            if (!validRemove) return;
        } else {
            validLock = AppLockPolicy.consumeLockNonce(incomingUserId, incomingPkg, incomingNonce);
            if (!validLock) return;
        }
        mRemoveLockNonceConsumed = validRemove;
        mLockNonceConsumed = validLock;
        clearPendingFinish();
        setIntent(intent);
        mPromptGeneration++;
        mPromptActive = false;
        mAuthenticated = false;
        if (mCancelSignal != null) {
            mCancelSignal.cancel();
            mCancelSignal = null;
        }
        readExtras(intent);
    }

    private boolean mRemoveLockNonceConsumed;
    private boolean mLockNonceConsumed;

    @Override
    protected void onResume() {
        super.onResume();
        if (!mAuthenticated && !mPromptActive) {
            triggerPrompt();
        }
    }

    @Override
    protected void onDestroy() {
        mPromptGeneration++;
        clearPendingFinish();
        if (mCancelSignal != null) {
            mCancelSignal.cancel();
            mCancelSignal = null;
        }
        super.onDestroy();
    }

    private void buildUi() {
        int pad = dp(32);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(pad, pad, pad, pad);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(pad + sys.left, pad + sys.top, pad + sys.right, pad + sys.bottom);
            return insets;
        });

        mIconView = new ImageView(this);
        int iconSize = dp(64);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSize, iconSize);
        iconLp.bottomMargin = dp(20);
        mIconView.setLayoutParams(iconLp);
        root.addView(mIconView);

        mTitleView = new TextView(this);
        mTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        mTitleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        mTitleView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        titleLp.bottomMargin = dp(8);
        mTitleView.setLayoutParams(titleLp);
        root.addView(mTitleView);

        mSubtitleView = new TextView(this);
        mSubtitleView.setText(R.string.applock_prompt_subtitle);
        mSubtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        mSubtitleView.setGravity(Gravity.CENTER);
        mSubtitleView.setAlpha(0.75f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.bottomMargin = dp(28);
        mSubtitleView.setLayoutParams(subLp);
        root.addView(mSubtitleView);

        Button retryBtn = new Button(this);
        retryBtn.setText(R.string.applock_unlock_button);
        retryBtn.setOnClickListener(v -> triggerPrompt());
        root.addView(retryBtn);

        setContentView(root);
    }

    private void readExtras(Intent intent) {
        if (intent == null) {
            finish();
            return;
        }
        mTargetPackage = intent.getStringExtra(AppLockPolicy.EXTRA_TARGET_PACKAGE);
        mNonce = intent.getStringExtra(AppLockPolicy.EXTRA_NONCE);
        mUserId = intent.getIntExtra(AppLockPolicy.EXTRA_USER_ID, 0);
        mRemoveLockMode = intent.getBooleanExtra(AppLockPolicy.EXTRA_REMOVE_LOCK, false);
        // Both modes need a verified single-use nonce registered via LocalSummaryProvider
        // so third-party apps cannot spoof BiometricPrompt or force cancelToHome().
        if (mTargetPackage == null || mTargetPackage.isEmpty()
                || mNonce == null || mNonce.isEmpty()
                || !AppLockPolicy.canLockPackage(mTargetPackage)) {
            finish();
            return;
        }
        if (mRemoveLockMode) {
            boolean ok = mRemoveLockNonceConsumed
                    || AppLockPolicy.consumeRemoveNonce(mTargetPackage, mNonce);
            mRemoveLockNonceConsumed = false;
            if (!ok) {
                finish();
                return;
            }
        } else {
            boolean ok = mLockNonceConsumed
                    || AppLockPolicy.consumeLockNonce(mUserId, mTargetPackage, mNonce);
            mLockNonceConsumed = false;
            if (!ok || !isPackageCurrentlyLocked(mTargetPackage)) {
                finish();
                return;
            }
        }
        String appLabel = mTargetPackage;
        Drawable icon = null;
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(mTargetPackage, 0);
            CharSequence cs = pm.getApplicationLabel(ai);
            if (cs != null && cs.length() > 0) {
                appLabel = cs.toString();
            }
            icon = pm.getApplicationIcon(ai);
        } catch (Throwable ignored) {
        }
        mAppLabel = appLabel;
        if (icon != null) {
            mIconView.setImageDrawable(icon);
        } else {
            mIconView.setImageResource(R.mipmap.ic_launcher);
        }
        mTitleView.setText(getString(
                mRemoveLockMode ? R.string.applock_remove_title : R.string.applock_prompt_title,
                appLabel));
        if (mSubtitleView != null) {
            mSubtitleView.setText(mRemoveLockMode
                    ? R.string.applock_remove_subtitle
                    : R.string.applock_prompt_subtitle);
        }
    }

    private boolean isPackageCurrentlyLocked(String pkg) {
        if (pkg == null) return false;
        SharedPreferences sp = getSharedPreferences(MainActivity.PREF_NAME, MODE_PRIVATE);
        if (!sp.getBoolean(AppLockPolicy.PREF_ENABLED, false)) {
            if (Settings.Global.getInt(getContentResolver(),
                    SettingsMirror.PREFIX + AppLockPolicy.PREF_ENABLED, 0) == 0) {
                return false;
            }
        }
        String csv = sp.getString(AppLockPolicy.PREF_PACKAGES, null);
        if (csv == null) {
            csv = Settings.Global.getString(getContentResolver(),
                    SettingsMirror.PREFIX + AppLockPolicy.PREF_PACKAGES);
        }
        return AppLockPolicy.parsePackages(csv).contains(pkg);
    }

    private void triggerPrompt() {
        if (mPromptActive || mAuthenticated
                || mTargetPackage == null || mNonce == null
                || isFinishing() || isDestroyed()) {
            return;
        }
        if (!canAuthenticateDevice(this)) {
            // Fail closed: no credential means no way to prove the user owns the device,
            // so never unlock/remove here. Remove mode just closes; lock mode goes home.
            Toast.makeText(getApplicationContext(), R.string.applock_no_credential, Toast.LENGTH_LONG).show();
            if (mRemoveLockMode) {
                finishNoAnim();
            } else {
                cancelToHome();
            }
            return;
        }
        final int gen = ++mPromptGeneration;
        mPromptActive = true;
        mCancelSignal = showBiometricPrompt(
                this,
                mTitleView.getText(),
                getString(mRemoveLockMode
                        ? R.string.applock_remove_subtitle
                        : R.string.applock_prompt_subtitle),
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                        if (gen != mPromptGeneration || isFinishing() || isDestroyed()) return;
                        mPromptActive = false;
                        mAuthenticated = true;
                        if (mRemoveLockMode) {
                            removeLockAndFinish();
                        } else {
                            notifyUnlockedAndFinish();
                        }
                    }

                    @Override
                    public void onAuthenticationError(int errorCode, CharSequence errString) {
                        if (gen != mPromptGeneration || isFinishing() || isDestroyed()) return;
                        mPromptActive = false;
                        if (mRemoveLockMode) {
                            finishNoAnim();
                        } else {
                            cancelToHome();
                        }
                    }
                });
    }

    private void removeLockAndFinish() {
        synchronized (AppLockPolicy.PREF_PACKAGES_LOCK) {
            SharedPreferences sp = getSharedPreferences(MainActivity.PREF_NAME, MODE_PRIVATE);
            String current = sp.getString(AppLockPolicy.PREF_PACKAGES, null);
            if (current == null) {
                current = Settings.Global.getString(getContentResolver(),
                        SettingsMirror.PREFIX + AppLockPolicy.PREF_PACKAGES);
            }
            String updated = AppLockPolicy.removePackage(current, mTargetPackage);
            sp.edit().putString(AppLockPolicy.PREF_PACKAGES, updated).apply();
            SettingsMirror.putString(this, AppLockPolicy.PREF_PACKAGES, updated);
        }
        String label = mAppLabel != null && !mAppLabel.isEmpty() ? mAppLabel : mTargetPackage;
        Toast.makeText(getApplicationContext(), getString(R.string.toast_applock_removed, label),
                Toast.LENGTH_SHORT).show();
        finishNoAnim();
    }

    private void notifyUnlockedAndFinish() {
        Intent ack = new Intent(AppLockPolicy.ACTION_UNLOCKED);
        ack.setPackage("com.android.systemui");
        ack.putExtra(AppLockPolicy.EXTRA_TARGET_PACKAGE, mTargetPackage);
        ack.putExtra(AppLockPolicy.EXTRA_NONCE, mNonce);
        ack.putExtra(AppLockPolicy.EXTRA_USER_ID, mUserId);
        sendBroadcast(ack);
        clearPendingFinish();
        mPendingFinishRunnable = () -> {
            mPendingFinishRunnable = null;
            if (!isFinishing() && !isDestroyed()) {
                finishNoAnim();
            }
        };
        mTitleView.postDelayed(mPendingFinishRunnable, 80L);
    }

    private void cancelToHome() {
        Intent home = new Intent(Intent.ACTION_MAIN);
        home.addCategory(Intent.CATEGORY_HOME);
        home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(home);
        } catch (Throwable ignored) {
        }
        finishNoAnim();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
