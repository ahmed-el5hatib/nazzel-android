package app.nazzel.android;

import android.content.Context;

import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;

/**
 * The lock, if he turns it on: the phone's own fingerprint, with the device PIN
 * as the way back in when a finger is wet, cut, or not enrolled.
 *
 * Nothing here stores a secret. Android holds the credential; this app only asks
 * whether it was given. Turning the lock on is itself behind an authentication,
 * so a phone left unlocked on a table cannot be made to open Nazzel freely.
 */
final class Lock {

    private static final int ALLOWED = BiometricManager.Authenticators.BIOMETRIC_WEAK
            | BiometricManager.Authenticators.DEVICE_CREDENTIAL;

    private Lock() {}

    /** Whether this phone can ask at all; a phone with no PIN and no finger cannot. */
    static boolean available(Context context) {
        try {
            return BiometricManager.from(context).canAuthenticate(ALLOWED)
                    == BiometricManager.BIOMETRIC_SUCCESS;
        } catch (Throwable t) {
            return false;
        }
    }

    static void ask(FragmentActivity activity, String title, String subtitle, Runnable onSuccess, Runnable onFail) {
        try {
            BiometricPrompt prompt = new BiometricPrompt(activity,
                    ContextCompat.getMainExecutor(activity),
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                            onSuccess.run();
                        }

                        @Override
                        public void onAuthenticationError(int code, CharSequence message) {
                            onFail.run();
                        }
                    });
            BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setAllowedAuthenticators(ALLOWED)
                    .build();
            prompt.authenticate(info);
        } catch (Throwable t) {
            onFail.run();
        }
    }
}
