package com.example.warehouse.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;

/**
 * The sign-in screen. Nothing else in the app opens until somebody signs in.
 *
 * Accounts belong to the central server, so the same username and password work
 * on the website and the desktop software. The first sign-in for an account has
 * to reach a server; after that this phone can sign the same person in offline
 * and keep queueing their work.
 */
public class LoginActivity extends AppCompatActivity {

    private WarehouseRepository repo;
    private TextInputEditText usernameEt;
    private TextInputEditText passwordEt;
    private TextView messageTv;
    private MaterialButton signInBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);
        setTitle("Sign in");

        repo = new WarehouseRepository(this);
        usernameEt = findViewById(R.id.et_login_username);
        passwordEt = findViewById(R.id.et_login_password);
        messageTv = findViewById(R.id.tv_login_message);
        signInBtn = findViewById(R.id.btn_login);

        signInBtn.setOnClickListener(v -> attemptSignIn());
    }

    private void attemptSignIn() {
        String username = text(usernameEt).trim();
        // Not trimmed: a space can be a real part of a password.
        String password = text(passwordEt);
        if (username.isEmpty() || password.isEmpty()) {
            showMessage("Enter both a username and a password");
            return;
        }

        setBusy(true);
        showMessage("Looking for a server and signing in...");
        repo.signInAsync(username, password, (how, error) -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            setBusy(false);
            if (error != null) {
                passwordEt.setText("");
                showMessage(error.getMessage());
                return;
            }
            startActivity(new Intent(this, MainActivity.class)
                    .putExtra(MainActivity.EXTRA_SIGN_IN_NOTE, how));
            finish();
        });
    }

    private void setBusy(boolean busy) {
        signInBtn.setEnabled(!busy);
        signInBtn.setText(busy ? "Signing in..." : "Sign in");
        usernameEt.setEnabled(!busy);
        passwordEt.setEnabled(!busy);
    }

    private void showMessage(String message) {
        messageTv.setText(message == null ? "Could not sign in" : message);
        messageTv.setVisibility(View.VISIBLE);
    }

    private static String text(TextInputEditText field) {
        return field.getText() == null ? "" : field.getText().toString();
    }
}
