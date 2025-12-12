package com.example.sosapp;
import android.Manifest; import android.content.pm.PackageManager; import android.location.Location; import android.os.Bundle; import android.os.Looper; import android.view.View; import android.view.Menu; import android.view.MenuItem; import android.widget.Button; import android.widget.TextView; import com.google.android.material.appbar.MaterialToolbar; // Minimal UI: single send button + stop; settings in toolbar import android.content.SharedPreferences;
import android.text.InputFilter; import android.text.InputType; import android.widget.EditText; import androidx.appcompat.app.AlertDialog; import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher; import
androidx.activity.result.contract.ActivityResultContracts; import androidx.annotation.NonNull; import androidx.appcompat.app.AppCompatActivity; import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.google.android.gms.location.FusedLocationProviderClient; import com.google.android.gms.location.LocationCallback; import com.google.android.gms.location.LocationRequest; import com.google.android.gms.location.LocationResult; import com.google.android.gms.location.LocationServices; import com.google.android.gms.location.Priority; import com.google.android.gms.tasks.OnSuccessListener; import com.google.android.gms.tasks.CancellationTokenSource;
import org.json.JSONObject;
public class MainActivity extends AppCompatActivity {
private FusedLocationProviderClient fusedLocationClient;
private Button btnSend, btnStop; private SharedPreferences prefs; private static final String PREFS = "sos_prefs"; private static final String KEY_CHILD_LOCK = "child_lock"; private static final String KEY_PIN = "pin_code"; private LocationCallback locationCallback; private LocationRequest locationRequest;
9
private boolean isTracking = false; private boolean isSending = false; private String currentSosId = null;
// IMPORTANT: Update this to your PC's LAN IP (phone must be on same Wi-Fi) private static final String DEFAULT_BASE_URL = "http://10.21.246.136:4000"; private static final String KEY_BASE_URL = "base_url"; private String baseUrl; private static final int MAX_RETRIES = 3;
private final ActivityResultLauncher<String[]> permissionLauncher = registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> { Boolean fine = result.getOrDefault(Manifest.permission.ACCESS_FINE_LOCATION, false); Boolean coarse = result.getOrDefault(Manifest.permission.ACCESS_COARSE_LOCATION, false); if
(Boolean.TRUE.equals(fine) || Boolean.TRUE.equals(coarse)) { fetchLocationAndShare(); } else {
Toast.makeText(this, "Location permission denied", Toast.LENGTH_SHORT).show();
}
});
@Override protected void onCreate(Bundle savedInstanceState) {
super.onCreate(savedInstanceState);
setContentView(R.layout.activity_main);
fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
MaterialToolbar toolbar = findViewById(R.id.toolbar); setSupportActionBar(toolbar); btnSend = findViewById(R.id.btn_send); btnStop = findViewById(R.id.btn_stop); prefs =
getSharedPreferences(PREFS, MODE_PRIVATE); if
(btnStop != null) { btnStop.setOnClickListener(v -> { if (!isTracking) return; if (prefs.getBoolean(KEY_CHILD_LOCK, false)) {
promptForPin(valid -> { if (valid) stopLiveTracking(); });
} else {
stopLiveTracking();
}
});
}
// High accuracy, 5s interval for demo locationRequest = new LocationRequest.Builder(5000)
.setMinUpdateIntervalMillis(3000)
.setPriority(Priority.PRIORITY_HIGH_ACCURACY)
10
.build();
// Wire the single SEND button
baseUrl = prefs.getString(KEY_BASE_URL, DEFAULT_BASE_URL);
if (btnSend != null) {
btnSend.setOnClickListener(v -> {
if (isTracking) {
Toast.makeText(this, "Already tracking. Tap Stop to end.", Toast.LENGTH_SHORT).show(); return;
} if (isSending) return; isSending = true;
btnSend.setEnabled(false); if
(prefs.getBoolean(KEY_CHILD_LOCK, false)) { promptForPin(valid -> {
if (valid) {
showCountdownAndSend();
} else {
isSending = false;
btnSend.setEnabled(true);
}
});
} else {
showCountdownAndSend();
}
}); }
// Server URL is editable from toolbar settings.
// Start connectivity indicator checkServerHealthPeriodically();
}
@Override public boolean onCreateOptionsMenu(Menu menu) {
getMenuInflater().inflate(R.menu.main_menu, menu);
return true;
}
@Override
public boolean onOptionsItemSelected(MenuItem item) {
if (item.getItemId() == R.id.action_settings) {
11
showSettingsDialog(); return true;
}
return super.onOptionsItemSelected(item);
}
private void showSettingsDialog() { final String[] items = new String[]{"Edit Server URL", "Set / Change PIN", "Clear PIN"}; new AlertDialog.Builder(this)
.setTitle("Settings")
.setItems(items, (d, which) -> { if (which == 0) {
showEditServerDialog();
} else if (which == 1) { showSetPinDialog();
} else if (which == 2) { prefs.edit().remove(KEY_PIN).putBoolean(KEY_CHILD_LOCK, false).apply(); Toast.makeText(this, "PIN cleared", Toast.LENGTH_SHORT).show();
}
})
.show();
}
private void showCountdownAndSend() {
final AlertDialog dlg = new AlertDialog.Builder(this) .setTitle("Sending SOS") .setMessage("Sending in 3…")
.setCancelable(false)
.setNegativeButton("Cancel", (d, w) -> { isSending = false; if (btnSend!=null) btnSend.setEnabled(true);
})
.create(); dlg.show();
final int[] seconds = {3}; final android.os.Handler
h = new android.os.Handler(); final Runnable tick = new Runnable() { @Override public void run() { seconds[0]--; if (!dlg.isShowing()) { return; } if (seconds[0] <= 0) { dlg.dismiss(); requestLocationThenShare();
} else {
dlg.setMessage("Sending in " + seconds[0] + "…"); h.postDelayed(this, 1000);
}
}
};
h.postDelayed(tick, 1000);
}
private void promptForPin(PinCallback cb) { final String existing = prefs.getString(KEY_PIN, null);
if (existing == null) { Toast.makeText(this, "Set a PIN first", Toast.LENGTH_SHORT).show(); showSetPinDialog(); return; }
final EditText input = new EditText(this);
input.setInputType(InputType.TYPE_CLASS_NUMBER |
InputType.TYPE_NUMBER_VARIATION_PASSWORD);
input.setFilters(new InputFilter[]{ new InputFilter.LengthFilter(6) });
12
new AlertDialog.Builder(this)
.setTitle("Enter PIN")
.setView(input)
.setPositiveButton("OK", (d,w) -> {
String v = input.getText().toString().trim(); cb.onResult(v.equals(existing));
})
.setNegativeButton("Cancel", (d,w) -> cb.onResult(false))
.setCancelable(false)
.show();
}
private void showSetPinDialog() {
final EditText input1 = new EditText(this);
input1.setHint("Enter PIN (4-6 digits)");
input1.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
input1.setFilters(new InputFilter[]{ new InputFilter.LengthFilter(6) });
new AlertDialog.Builder(this)
.setTitle("Set PIN")
.setView(input1)
.setPositiveButton("Next", (d,w) -> {
String p1 = input1.getText().toString().trim(); if (p1.length() < 4) { Toast.makeText(this, "PIN must be 4-6 digits", Toast.LENGTH_SHORT).show(); return; }
final EditText input2 = new EditText(this);
input2.setHint("Confirm PIN");
input2.setInputType(InputType.TYPE_CLASS_NUMBER |
InputType.TYPE_NUMBER_VARIATION_PASSWORD);
input2.setFilters(new InputFilter[]{ new InputFilter.LengthFilter(6) });
new AlertDialog.Builder(this)
.setTitle("Confirm PIN")
.setView(input2)
.setPositiveButton("Save", (d2,w2) -> {
String p2 = input2.getText().toString().trim(); if (!p1.equals(p2)) { Toast.makeText(this, "PINs do not match", Toast.LENGTH_SHORT).show(); return; }
prefs.edit().putString(KEY_PIN, p2).apply();
prefs.edit().putBoolean(KEY_CHILD_LOCK, true).apply();
Toast.makeText(this, "PIN saved & Child Lock enabled",
Toast.LENGTH_SHORT).show();
})
.setNegativeButton("Cancel", null)
.show();
})
.setNegativeButton("Cancel", null)
.show();
}
13
private interface PinCallback { void onResult(boolean valid); }
private void requestLocationThenShare() { if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
ActivityCompat.checkSelfPermission(this,
Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
permissionLauncher.launch(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
Manifest.permission.ACCESS_COARSE_LOCATION}); return;
}
fetchLocationAndShare();
} private void fetchLocationAndShare() {
try {
if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) !=
PackageManager.PERMISSION_GRANTED &&
ActivityCompat.checkSelfPermission(this,
Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
Toast.makeText(this, "Location permission missing", Toast.LENGTH_SHORT).show(); return;
}
// Prefer a fresh high-accuracy fix
CancellationTokenSource cts = new CancellationTokenSource();
LocationServices.getFusedLocationProviderClient(this)
.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.getToken())
.addOnSuccessListener(loc -> { if (loc != null) { shareSOSWithLocation(loc);
} else {
// Fallback to last known location fusedLocationClient.getLastLocation().addOnSuccessListener(new OnSuccessListener<Location>() {
@Override
public void onSuccess(Location location) {
if (location != null) {
shareSOSWithLocation(location); } else {
Toast.makeText(MainActivity.this, "Couldn't get location. Move a bit and try again.",
Toast.LENGTH_SHORT).show();
}
}
});
}
})
.addOnFailureListener(err -> {
Toast.makeText(MainActivity.this, "Location error: " + err.getMessage(),
Toast.LENGTH_SHORT).show();
});
} catch (Exception e) {
Toast.makeText(this, "Error getting location: " + e.getMessage(), Toast.LENGTH_LONG).show();
}
}
14
private void shareSOSWithLocation(@NonNull Location location) {
// Only send to dispatch server in background (no sharing text to other apps) sendToDispatchServer(location);
}
private void sendToDispatchServer(@NonNull Location location) {
// For dev, assume local server running on same LAN. Replace BASE_URL if needed.
if (currentSosId != null) { isSending = false; if (btnSend!=null) btnSend.setEnabled(true); return; } final String endpoint = baseUrl + "/api/sos"; final double lat = location.getLatitude(); final double lng = location.getLongitude();
final String place = nearestCityName(lat, lng);
new Thread(() -> {
try {
JSONObject body = new JSONObject(); body.put("name", JSONObject.NULL);
body.put("phone", JSONObject.NULL);
body.put("lat", lat); body.put("lng", lng); body.put("place", place);
body.put("forceNew", true); // bypass any server-side dedup
body.put("category", "General"); // Default category since we removed chip handling
String resp = postJsonWithRetry(endpoint, body, MAX_RETRIES); if (resp != null) { String sosId = null;
try { sosId = new JSONObject(resp).optString("sosId", null); } catch (Exception ignore) {}
if (sosId != null) { final String id = sosId; runOnUiThread(() -> { currentSosId = id; startLiveTracking();
Toast.makeText(MainActivity.this, "SOS sent. Live tracking started",
Toast.LENGTH_SHORT).show();
if (btnStop != null) btnStop.setVisibility(View.VISIBLE);
isSending = false;
});
} else {
runOnUiThread(() -> {
Toast.makeText(MainActivity.this, "SOS sent", Toast.LENGTH_SHORT).show(); isSending = false; if (btnSend!=null) btnSend.setEnabled(true);
});
}
} else {
// You can log or show a toast on failure if desired runOnUiThread(() -> {
Toast.makeText(MainActivity.this, "Failed to send SOS. Check IP/Firewall/Wi-Fi.",
Toast.LENGTH_SHORT).show();
isSending = false; if
(btnSend!=null) btnSend.setEnabled(true);
});
}
} catch (Exception e) { runOnUiThread(() -> {
15
Toast.makeText(MainActivity.this, "Network error sending SOS", Toast.LENGTH_SHORT).show(); isSending = false; if (btnSend!=null) btnSend.setEnabled(true);
});
}
}).start();
}
// No slider anymore
private void showEditServerDialog() {
final EditText input = new EditText(this); input.setText(baseUrl); new AlertDialog.Builder(this)
.setTitle("Server URL")
.setView(input)
.setPositiveButton("Save", (d,w) -> {
String v = input.getText().toString().trim();
if (!v.startsWith("http")) { Toast.makeText(this, "Enter a valid http:// or https:// URL", Toast.LENGTH_SHORT).show(); return; }
baseUrl = v; prefs.edit().putString(KEY_BASE_URL, v).apply(); // No inline server text in UI; configured via Settings.
})
.setNegativeButton("Cancel", null)
.show();
}
private void checkServerHealthPeriodically() { final android.os.Handler h = new android.os.Handler(); final Runnable r = new Runnable() { @Override public void run() { updateHealthOnce(); h.postDelayed(this, 5000);
}
};
h.post(r);
}
private void updateHealthOnce() { new Thread(() -> { boolean online = false;
try {
java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(baseUrl + "/health").openConnection();
c.setConnectTimeout(2000); c.setReadTimeout(2000); c.setRequestMethod("GET");
int code = c.getResponseCode(); online = (code == 200); c.disconnect();
} catch (Exception ignore) {} final boolean isOnline = online;
runOnUiThread(() -> {
TextView tv = findViewById(R.id.txt_status); if (tv != null) { tv.setText(isOnline ? "● Online" : "● Offline"); int col = ContextCompat.getColor(this, isOnline ? R.color.online_green : R.color.offline_red); tv.setTextColor(col);
}
16
});
}).start(); }
private void startLiveTracking() {
if (currentSosId == null || isTracking) return; if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
ActivityCompat.checkSelfPermission(this,
Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) { return;
}
locationCallback = new LocationCallback() {
@Override
public void onLocationResult(@NonNull LocationResult locationResult) {
for (Location loc : locationResult.getLocations()) {
if (loc != null) sendLocationUpdateToServer(loc);
}
}
};
fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback,
Looper.getMainLooper()); isTracking = true;
}
private void stopLiveTracking() { if (locationCallback != null) {
fusedLocationClient.removeLocationUpdates(locationCallback); locationCallback = null;
} isTracking = false;
currentSosId = null;
Toast.makeText(this, "Live tracking stopped", Toast.LENGTH_SHORT).show(); if (btnStop != null) btnStop.setVisibility(View.GONE);
}
private void sendLocationUpdateToServer(@NonNull Location location) {
if (currentSosId == null) return; final String endpoint = baseUrl +
"/api/sos/update/" + currentSosId; final double lat = location.getLatitude(); final double lng = location.getLongitude(); final String place = nearestCityName(lat, lng);
new Thread(() -> {
try {
JSONObject body = new JSONObject(); body.put("lat", lat); body.put("lng", lng); body.put("place", place);
postJsonWithRetry(endpoint, body, 1); // fire-and-forget, minimal retry
} catch (Exception ignore) {
}
}).start();
}
// --- Simple nearest-city heuristic for India to produce a short place name offline --- private static class City {
17
final String name; final double lat; final double lng;
City(String n, double a, double o) { name = n; lat = a; lng = o; }
}
private static final City[] CITIES = new City[] {
new City("Mumbai", 19.0760, 72.8777), new City("Delhi", 28.6139, 77.2090), new City("Bengaluru", 12.9716, 77.5946), new
City("Hyderabad", 17.3850, 78.4867), new
City("Ahmedabad", 23.0225, 72.5714), new
City("Chennai", 13.0827, 80.2707), new
City("Kolkata", 22.5726, 88.3639), new
City("Pune", 18.5204, 73.8567), new
City("Jaipur", 26.9124, 75.7873), new
City("Surat", 21.1702, 72.8311), new City("Lucknow", 26.8467, 80.9462), new City("Bhopal", 23.2599, 77.4126)
};
private String nearestCityName(double lat, double lng) { String best = "Nearby"; // fallback double bestKm = Double.MAX_VALUE;
for (City c : CITIES) { double d =
haversineKm(lat, lng, c.lat, c.lng);
if (d < bestKm) { bestKm = d; best = c.name; }
}
return best;
}
private double haversineKm(double lat1, double lon1, double lat2, double lon2) {
final double R = 6371.0; // km double dLat = Math.toRadians(lat2 - lat1); double dLon = Math.toRadians(lon2 - lon1); double a = Math.sin(dLat/2) * Math.sin(dLat/2) +
Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
Math.sin(dLon/2) * Math.sin(dLon/2); double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a)); return R * c;
}
// --- Networking helpers --- private String postJsonWithRetry(String url, JSONObject body, int maxAttempts) { int attempt = 0; long backoffMs = 500; // initial backoff while (attempt < Math.max(1, maxAttempts)) { attempt++; java.net.HttpURLConnection
conn = null; try {
java.net.URL u = new java.net.URL(url); conn = (java.net.HttpURLConnection) u.openConnection(); conn.setRequestMethod("POST");
conn.setConnectTimeout(15000); conn.setReadTimeout(15000); conn.setDoOutput(true);
conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
byte[] payload = body.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
try (java.io.OutputStream os = conn.getOutputStream()) {
os.write(payload);
18
}
int code = conn.getResponseCode();
if (code >= 200 && code < 300) {
try (java.io.InputStream is = conn.getInputStream()) { return new String(is.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
}
}
} catch (Exception ignore) {
} finally {
if (conn != null) conn.disconnect();
}
try { Thread.sleep(backoffMs); } catch (InterruptedException ignored) { }
backoffMs = Math.min(4000, backoffMs * 2);
} return null; }
}
