package com.example.warehouse.ui.security;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import org.json.JSONObject;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.example.warehouse.model.Product;
import com.example.warehouse.model.StockMovement.MovementType;
import com.example.warehouse.model.WarehouseSimulation;
import com.example.warehouse.ui.MainActivity;
import com.example.warehouse.ui.RefreshableFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.snackbar.Snackbar;
import com.journeyapps.barcodescanner.ScanContract;
import com.journeyapps.barcodescanner.ScanOptions;

/**
 * Security Radar (Z-score anomalies + ledger audit) and token-authenticated QR pairing & sync.
 */
public class SecuritySyncFragment extends Fragment implements RefreshableFragment {
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private WarehouseRepository repo;
    private final LanHttpClient lanClient = new LanHttpClient();
    private TextView alertsTv;
    private TextView modeStatusTv;
    private View manualSetupPanel;
    private EditText lanUrlEt;
    private Spinner skuSp;
    private Spinner typeSp;
    private EditText qtyEt;
    private TextView lanRespTv;
    private MaterialButton disconnectBtn;
    private MaterialButton syncNowBtn;
    private List<Product> products = new ArrayList<>();

    private final ActivityResultLauncher<ScanOptions> pairQrLauncher =
            registerForActivityResult(new ScanContract(), result -> {
                if (result.getContents() != null) {
                    handleScannedPairing(result.getContents().trim());
                } else if (getView() != null) {
                    Snackbar.make(getView(), "QR scan cancelled", Snackbar.LENGTH_SHORT).show();
                }
            });

    private final ActivityResultLauncher<String> cameraPermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) {
                    launchPairingQrScanner();
                } else {
                    manualSetupPanel.setVisibility(View.VISIBLE);
                    if (getView() != null) {
                        Snackbar.make(getView(), "Camera permission needed for QR pairing — use Manual Setup", Snackbar.LENGTH_SHORT).show();
                    }
                }
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_security_sync, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        repo = new WarehouseRepository(requireContext());
        alertsTv = view.findViewById(R.id.tv_sec_alerts);
        modeStatusTv = view.findViewById(R.id.tv_server_mode_status);
        MaterialButton scanBtn = view.findViewById(R.id.btn_sec_scan);
        MaterialButton pairQrBtn = view.findViewById(R.id.btn_pair_qr);
        MaterialButton toggleManualBtn = view.findViewById(R.id.btn_toggle_manual);
        manualSetupPanel = view.findViewById(R.id.ll_manual_setup);
        lanUrlEt = view.findViewById(R.id.et_lan_url);
        MaterialButton emulatorBtn = view.findViewById(R.id.btn_fill_emulator);
        MaterialButton connectBtn = view.findViewById(R.id.btn_connect_sync);
        syncNowBtn = view.findViewById(R.id.btn_sync_now);
        disconnectBtn = view.findViewById(R.id.btn_disconnect_server);
        skuSp = view.findViewById(R.id.sp_lan_sku);
        typeSp = view.findViewById(R.id.sp_lan_type);
        qtyEt = view.findViewById(R.id.et_lan_qty);
        lanRespTv = view.findViewById(R.id.tv_lan_resp);
        MaterialButton pingBtn = view.findViewById(R.id.btn_lan_ping);
        MaterialButton sendBtn = view.findViewById(R.id.btn_lan_send);

        String savedUrl = repo.getServerUrl();
        if (!savedUrl.isEmpty()) {
            lanUrlEt.setText(savedUrl);
        } else if (isEmulator()) {
            lanUrlEt.setText("http://10.0.2.2:8085");
        }
        if (isEmulator()) {
            emulatorBtn.setVisibility(View.VISIBLE);
        }

        typeSp.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item,
                new MovementType[]{MovementType.RECEIPT, MovementType.DISPATCH, MovementType.ADJUSTMENT}));

        scanBtn.setOnClickListener(v -> runSecurityAudit(true));
        pairQrBtn.setOnClickListener(v -> startQrPairing());
        toggleManualBtn.setOnClickListener(v -> manualSetupPanel.setVisibility(
                manualSetupPanel.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        emulatorBtn.setOnClickListener(v -> lanUrlEt.setText("http://10.0.2.2:8085"));

        connectBtn.setOnClickListener(v -> connectAndSync(lanUrlEt.getText().toString().trim()));

        // Works whether or not we are already paired: offline it goes looking
        // for a server first, which is what makes the QR code optional.
        syncNowBtn.setOnClickListener(v -> {
            if (repo.isServerMode()) {
                lanRespTv.setText("Uploading queued changes and refreshing...");
                repo.syncFromServerAsync((ok, err) -> {
                    if (!isAdded()) return;
                    if (err != null) {
                        lanRespTv.setText("Sync failed: " + err.getMessage()
                                + "\n" + repo.pendingSyncCount() + " change(s) still queued on this phone.");
                    } else {
                        lanRespTv.setText(repo.lastSyncNote());
                        notifyShellRefresh();
                    }
                    updateServerModeBanner();
                });
                return;
            }
            lanRespTv.setText("Looking for a server...");
            repo.autoConnectAsync((source, err) -> {
                if (!isAdded()) return;
                if (err != null) {
                    lanRespTv.setText("Could not connect: " + err.getMessage());
                } else if (source == null) {
                    lanRespTv.setText("No server found. Your work is saved on this phone and will "
                            + "upload by itself once a connection is back."
                            + "\n" + repo.pendingSyncCount() + " change(s) queued.");
                } else {
                    lanRespTv.setText("Connected automatically to " + source + " · " + repo.lastSyncNote());
                    notifyShellRefresh();
                }
                updateServerModeBanner();
            });
        });

        disconnectBtn.setOnClickListener(v -> {
            repo.disconnectServer();
            lanRespTv.setText("Offline · Switched to Standalone mode.");
            updateServerModeBanner();
            if (getActivity() instanceof MainActivity ma) {
                ma.refreshAll();
            }
        });

        pingBtn.setOnClickListener(v -> {
            lanRespTv.setText("Checking server connection...");
            String targetUrl = repo.isServerMode() ? repo.getServerUrl() : lanUrlEt.getText().toString().trim();
            lanClient.get(targetUrl, repo.getServerToken(), "/api/health", res -> {
                if (isAdded()) lanRespTv.setText(res);
            });
        });
        sendBtn.setOnClickListener(v -> {
            if (products.isEmpty()) return;
            Product p = products.get(Math.max(0, skuSp.getSelectedItemPosition()));
            MovementType t = (MovementType) typeSp.getSelectedItem();
            int qty;
            try {
                qty = Integer.parseInt(qtyEt.getText().toString().trim());
            } catch (NumberFormatException ex) {
                lanRespTv.setText("Invalid quantity");
                return;
            }
            lanRespTv.setText("Transmitting scan...");
            String targetUrl = repo.isServerMode() ? repo.getServerUrl() : lanUrlEt.getText().toString().trim();
            lanClient.postScan(targetUrl, repo.getServerToken(), p.id(), t.name(), qty, res -> {
                if (!isAdded()) return;
                lanRespTv.setText(res);
                if (repo.isServerMode()) {
                    repo.syncFromServerAsync((ok, err) -> {
                        if (isAdded() && err == null && Boolean.TRUE.equals(ok)) {
                            notifyShellRefresh();
                        }
                    });
                }
            });
        });

        runSecurityAudit(false);
    }

    private void connectAndSync(String url) {
        lanRespTv.setText("Checking the address and syncing...");
        repo.connectToServerAsync(url, (note, err) -> {
            if (!isAdded()) return;
            if (err != null) {
                lanRespTv.setText("Could not connect: " + err.getMessage());
            } else {
                manualSetupPanel.setVisibility(View.GONE);
                lanRespTv.setText(note);
                notifyShellRefresh();
            }
            updateServerModeBanner();
        });
    }

    private void startQrPairing() {
        boolean hasCamera = requireContext().getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY);
        if (!hasCamera) {
            manualSetupPanel.setVisibility(View.VISIBLE);
            if (getView() != null) {
                Snackbar.make(getView(), "No camera detected — enter pairing key in Manual Setup", Snackbar.LENGTH_SHORT).show();
            }
            return;
        }
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            launchPairingQrScanner();
        } else {
            cameraPermLauncher.launch(Manifest.permission.CAMERA);
        }
    }

    private void launchPairingQrScanner() {
        ScanOptions options = new ScanOptions();
        options.setPrompt("Point camera at QR code on workstation");
        options.setBeepEnabled(true);
        options.setOrientationLocked(false);
        pairQrLauncher.launch(options);
    }

    private void handleScannedPairing(String raw) {
        try {
            JSONObject obj = new JSONObject(raw);
            String url = obj.optString("u", "").trim();
            if (url.isEmpty()) {
                throw new IllegalArgumentException("That QR code has no server address in it");
            }
            lanUrlEt.setText(url);
            connectAndSync(url);
        } catch (Exception ex) {
            lanRespTv.setText("QR error: " + ex.getMessage());
        }
    }

    private static boolean isEmulator() {
        String fp = Build.FINGERPRINT == null ? "" : Build.FINGERPRINT.toLowerCase(Locale.US);
        String hw = Build.HARDWARE == null ? "" : Build.HARDWARE.toLowerCase(Locale.US);
        return fp.contains("generic") || fp.contains("emulator") || hw.contains("ranchu") || hw.contains("goldfish");
    }

    private void notifyShellRefresh() {
        if (getActivity() instanceof MainActivity ma) {
            ma.refreshAll();
        } else {
            refreshData();
        }
    }

    private void updateServerModeBanner() {
        if (repo == null || modeStatusTv == null) return;
        boolean connected = repo.isServerMode();
        // Sync stays available offline so it can go looking for a server.
        syncNowBtn.setEnabled(true);
        disconnectBtn.setEnabled(connected);

        int queued = repo.pendingSyncCount();
        String waiting = queued == 0
                ? "Nothing waiting to upload"
                : queued + " change(s) saved here, waiting to upload";
        var user = repo.signedInUser();
        if (user != null) {
            waiting = "Signed in as " + user.displayName() + " (" + user.role() + ")\n" + waiting;
        }

        if (!connected) {
            String mode = repo.isAutoConnectEnabled()
                    ? "Offline · will reconnect by itself"
                    : "Offline · working offline by choice";
            if (!repo.hasServerSession()) {
                mode = "Offline · signed in on this phone only";
            }
            modeStatusTv.setText("Status: " + mode + "\n" + waiting);
            return;
        }
        modeStatusTv.setText("Status: checking connection...\n" + waiting);
        repo.checkServerReachableAsync((ok, err) -> {
            if (!isAdded() || modeStatusTv == null) return;
            int stillQueued = repo.pendingSyncCount();
            String note = stillQueued == 0
                    ? "Nothing waiting to upload"
                    : stillQueued + " change(s) saved here, waiting to upload";
            if (!repo.isServerMode()) {
                modeStatusTv.setText("Status: Offline · will reconnect by itself\n" + note);
            } else if (Boolean.TRUE.equals(ok)) {
                modeStatusTv.setText("Status: Online · " + repo.getServerUrl() + "\n" + note);
            } else {
                modeStatusTv.setText("Status: Offline · server not answering\n" + note);
            }
        });
    }

    @Override
    public void refreshData() {
        runSecurityAudit(false);
    }

    private void runSecurityAudit(boolean showFeedback) {
        if (repo == null || alertsTv == null) return;
        updateServerModeBanner();
        products = repo.getAllProducts();
        var labels = new ArrayList<String>();
        for (var p : products) labels.add(p.id() + " · " + p.name());
        skuSp.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item, labels));

        var integrity = repo.verifyLedgerIntegrity();
        var alerts = WarehouseSimulation.detectAnomalies(products, repo.getAllMovementsChronological(), integrity);
        String checkedAt = LocalTime.now().format(TIME_FMT);
        var sb = new StringBuilder("Last audited: ").append(checkedAt)
                .append(" · ").append(alerts.size()).append(" alert(s)\n")
                .append(integrity.detail()).append("\n\n");
        if (alerts.isEmpty()) {
            sb.append("No anomalies detected.");
        } else {
            for (var a : alerts) {
                sb.append(String.format(Locale.US, "[%s] %s (%s)\n%s\n-> %s\n\n",
                        a.severity(), a.category(), a.subjectId(), a.summary(), a.recommendation()));
            }
        }
        alertsTv.setText(sb.toString().trim());
        if (showFeedback && getView() != null) {
            String toast = (integrity.valid() ? "Audit passed" : "Audit warning")
                    + " (" + checkedAt + ") · " + alerts.size() + " alert(s)";
            Snackbar.make(getView(), toast, Snackbar.LENGTH_SHORT).show();
        }
    }
}
