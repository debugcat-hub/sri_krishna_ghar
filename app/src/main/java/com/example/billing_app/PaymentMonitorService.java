package com.example.billing_app;

import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.os.Build;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;

public class PaymentMonitorService extends Service {

    private static final String TAG = "PaymentMonitor";
    private static final String CHANNEL_ID = "payment_monitor_channel";
    private static final int NOTIFICATION_ID = 1001;

    // Server configuration
    private static final String SERVER_URL = "https://server-skg.onrender.com";
    private static final String API_KEY = "ecbac5ba9accd36461e95cd43930415fea7149dcb7e684e625b907a2f4e537cc";
    private static final int POLL_INTERVAL = 8000; // 8 seconds
    private static final int INITIAL_DELAY = 3000; // Wait 3 seconds before first poll

    // Bluetooth
    private BluetoothAdapter bluetoothAdapter;

    // Handler for polling
    private Handler pollHandler;
    private Runnable pollRunnable;
    private boolean isRunning = false;

    // Wake lock
    private PowerManager.WakeLock wakeLock;

    // Track processed payments
    private Map<String, Long> processedPaymentIds = new HashMap<>();
    private static final long PROCESSED_ID_EXPIRY = 10 * 60 * 1000; // 10 minutes

    // Text-to-Speech with Queue
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private boolean isSpeaking = false;
    private Queue<String> ttsQueue = new LinkedList<>();
    private List<String> pendingTokens = new ArrayList<>();
    private Handler ttsHandler = new Handler(Looper.getMainLooper());
    private static final long TTS_BATCH_DELAY = 2000; // Wait 2 seconds to batch tokens

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "=== PAYMENT MONITOR SERVICE CREATED ===");

        // Acquire wake lock
        PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PaymentMonitor::WakeLock");
        wakeLock.acquire(60*60*1000L); // 1 hour

        createNotificationChannel();
        startForeground(NOTIFICATION_ID, getNotification("Initializing payment monitor..."));

        bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
        pollHandler = new Handler(Looper.getMainLooper());

        // Initialize Text-to-Speech
        initializeTTS();

        // Start polling after delay
        pollHandler.postDelayed(this::startPolling, INITIAL_DELAY);
    }

    private void initializeTTS() {
        tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
            @Override
            public void onInit(int status) {
                if (status == TextToSpeech.SUCCESS) {
                    int result = tts.setLanguage(Locale.US);
                    if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                        Log.e(TAG, "❌ TTS: Language not supported");
                        ttsReady = false;
                    } else {
                        ttsReady = true;
                        tts.setPitch(1.0f);
                        tts.setSpeechRate(0.95f); // Slightly slower for clarity
                        Log.d(TAG, "✅ TTS: Initialized successfully");

                        // Set utterance progress listener
                        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                            @Override
                            public void onStart(String utteranceId) {
                                isSpeaking = true;
                                Log.d(TAG, "🔊 TTS: Started speaking - " + utteranceId);
                            }

                            @Override
                            public void onDone(String utteranceId) {
                                isSpeaking = false;
                                Log.d(TAG, "✅ TTS: Finished speaking - " + utteranceId);
                                // Process next item in queue
                                ttsHandler.post(() -> processNextTTSMessage());
                            }

                            @Override
                            public void onError(String utteranceId) {
                                isSpeaking = false;
                                Log.e(TAG, "❌ TTS: Error speaking - " + utteranceId);
                                // Try next item in queue
                                ttsHandler.post(() -> processNextTTSMessage());
                            }
                        });
                    }
                } else {
                    Log.e(TAG, "❌ TTS: Initialization failed");
                    ttsReady = false;
                }
            }
        });
    }

    /**
     * Converts token number to natural speech format
     * Examples: "4453" -> "forty four fifty three"
     *          "123" -> "one twenty three"
     *          "45" -> "forty five"
     */
    private String tokenToSpeech(String tokenNumber) {
        try {
            // Remove any non-digit characters
            tokenNumber = tokenNumber.replaceAll("[^0-9]", "");

            if (tokenNumber.isEmpty()) {
                return tokenNumber;
            }

            int length = tokenNumber.length();

            // For single digit: just say the digit
            if (length == 1) {
                return tokenNumber;
            }

            // For 2 digits: say as a number (e.g., "45" -> "forty five")
            if (length == 2) {
                return tokenNumber;
            }

            // For 3+ digits: break into pairs from the left
            // Example: "4453" -> "44 53" -> "forty four, fifty three"
            // Example: "123" -> "1 23" -> "one, twenty three"
            StringBuilder speechFormat = new StringBuilder();

            for (int i = 0; i < length; i += 2) {
                if (i > 0) {
                    speechFormat.append(", ");
                }

                // If we have at least 2 digits left
                if (i + 1 < length) {
                    speechFormat.append(tokenNumber.substring(i, i + 2));
                } else {
                    // Last single digit
                    speechFormat.append(tokenNumber.substring(i));
                }
            }

            return speechFormat.toString();
        } catch (Exception e) {
            Log.e(TAG, "Error formatting token: " + e.getMessage());
            return tokenNumber;
        }
    }

    /**
     * Adds a token to the pending list and schedules batched announcement
     */
    private void queueTokenAnnouncement(String tokenNumber) {
        synchronized (pendingTokens) {
            pendingTokens.add(tokenNumber);
            Log.d(TAG, "📝 Added token to pending list: " + tokenNumber);
        }

        // Remove any existing callback and set a new one
        ttsHandler.removeCallbacks(batchAnnouncementRunnable);
        ttsHandler.postDelayed(batchAnnouncementRunnable, TTS_BATCH_DELAY);
    }

    private Runnable batchAnnouncementRunnable = new Runnable() {
        @Override
        public void run() {
            announcePendingTokens();
        }
    };

    /**
     * Announces all pending tokens in one message
     */
    private void announcePendingTokens() {
        List<String> tokensToAnnounce;

        synchronized (pendingTokens) {
            if (pendingTokens.isEmpty()) {
                return;
            }

            tokensToAnnounce = new ArrayList<>(pendingTokens);
            pendingTokens.clear();
        }

        StringBuilder message = new StringBuilder();

        if (tokensToAnnounce.size() == 1) {
            // Single token: "Token number 44, 53 paid"
            String token = tokensToAnnounce.get(0);
            message.append("Token number ")
                    .append(tokenToSpeech(token))
                    .append(" paid");
        } else {
            // Multiple tokens: "Token numbers 44, 53, 32, 15, and 67, 89 have been paid"
            message.append("Token numbers ");

            for (int i = 0; i < tokensToAnnounce.size(); i++) {
                if (i > 0) {
                    if (i == tokensToAnnounce.size() - 1) {
                        message.append(", and ");
                    } else {
                        message.append(", ");
                    }
                }
                message.append(tokenToSpeech(tokensToAnnounce.get(i)));
            }

            message.append(" have been paid");
        }

        String announcement = message.toString();
        Log.d(TAG, "🎙️ Batched announcement: " + announcement);

        // Add to TTS queue
        addToTTSQueue(announcement);
    }

    /**
     * Adds a message to the TTS queue
     */
    private void addToTTSQueue(String message) {
        synchronized (ttsQueue) {
            ttsQueue.offer(message);
            Log.d(TAG, "➕ Added to TTS queue. Queue size: " + ttsQueue.size());
        }

        // If not currently speaking, start processing
        if (!isSpeaking) {
            processNextTTSMessage();
        }
    }

    /**
     * Processes the next message in the TTS queue
     */
    private void processNextTTSMessage() {
        if (tts == null || !ttsReady) {
            Log.w(TAG, "⚠️ TTS not ready");
            return;
        }

        String message;
        synchronized (ttsQueue) {
            if (ttsQueue.isEmpty()) {
                Log.d(TAG, "📭 TTS queue empty");
                return;
            }
            message = ttsQueue.poll();
        }

        if (message != null && !message.isEmpty()) {
            isSpeaking = true;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                String utteranceId = "payment_" + System.currentTimeMillis();
                tts.speak(message, TextToSpeech.QUEUE_FLUSH, null, utteranceId);
            } else {
                HashMap<String, String> params = new HashMap<>();
                params.put(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "payment_" + System.currentTimeMillis());
                tts.speak(message, TextToSpeech.QUEUE_FLUSH, params);
            }

            Log.d(TAG, "🔊 TTS Speaking: " + message);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.d(TAG, "Service started/restarted");
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Payment Monitor",
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Monitors and queues customer payment receipts");

            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private android.app.Notification getNotification(String message) {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("SKG Payment Monitor")
                .setContentText(message)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .build();
    }

    private void updateNotification(String message) {
        Log.d(TAG, "📱 " + message);
        NotificationManagerCompat manager = NotificationManagerCompat.from(this);
        if (ActivityCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
            manager.notify(NOTIFICATION_ID, getNotification(message));
        }
    }

    private void startPolling() {
        if (isRunning) {
            Log.w(TAG, "Polling already running");
            return;
        }

        isRunning = true;
        Log.d(TAG, "=== STARTING POLLING ===");
        Log.d(TAG, "Server: " + SERVER_URL);
        Log.d(TAG, "Interval: " + (POLL_INTERVAL/1000) + "s");

        updateNotification("✅ Monitoring payments (Every " + (POLL_INTERVAL/1000) + "s)");

        pollRunnable = new Runnable() {
            @Override
            public void run() {
                if (isRunning) {
                    cleanExpiredPaymentIds();
                    checkForNewPayments();
                    pollHandler.postDelayed(this, POLL_INTERVAL);
                }
            }
        };

        pollHandler.post(pollRunnable);
    }

    private void cleanExpiredPaymentIds() {
        long currentTime = System.currentTimeMillis();
        Iterator<Map.Entry<String, Long>> iterator = processedPaymentIds.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Long> entry = iterator.next();
            if (currentTime - entry.getValue() > PROCESSED_ID_EXPIRY) {
                iterator.remove();
            }
        }
    }

    private void checkForNewPayments() {
        new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                String urlString = SERVER_URL + "/api/latest-paid-bill";
                Log.d(TAG, "📡 Polling: " + urlString);

                URL url = new URL(urlString);
                connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("GET");
                connection.setRequestProperty("x-api-key", API_KEY);
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(15000);

                int responseCode = connection.getResponseCode();

                if (responseCode == HttpURLConnection.HTTP_OK) {
                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(connection.getInputStream())
                    );
                    StringBuilder response = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        response.append(line);
                    }
                    reader.close();

                    String responseStr = response.toString();
                    Log.d(TAG, "🎯 NEW PAYMENT RECEIVED");

                    JSONObject billData = new JSONObject(responseStr);
                    String paymentId = billData.getString("paymentId");
                    String tokenNumber = billData.getString("tokenNumber");
                    double amount = billData.optDouble("amount", 0);

                    Log.d(TAG, "💳 Payment: " + paymentId);
                    Log.d(TAG, "🎫 Token: #" + tokenNumber);
                    Log.d(TAG, "💰 Amount: ₹" + amount);

                    // Check if already processed
                    if (processedPaymentIds.containsKey(paymentId)) {
                        Log.d(TAG, "⚠️ DUPLICATE - Already processed: " + paymentId);
                        return;
                    }

                    // Add to processed map
                    processedPaymentIds.put(paymentId, System.currentTimeMillis());
                    Log.d(TAG, "✅ Added to processed list");

                    // QUEUE TOKEN FOR ANNOUNCEMENT (batched with 2-second window)
                    pollHandler.post(() -> queueTokenAnnouncement(tokenNumber));

                    // Queue customer bill for printing (PRIORITY 2)
                    queueCustomerBill(billData);

                    // Update dashboard - Customer bill queued
                    sendDashboardUpdate("CUSTOMER_BILL_QUEUED", tokenNumber);

                } else if (responseCode == HttpURLConnection.HTTP_NO_CONTENT) {
                    Log.d(TAG, "ℹ️ No new payments");
                } else {
                    Log.w(TAG, "⚠️ Unexpected response: " + responseCode);
                }

            } catch (Exception e) {
                Log.e(TAG, "❌ Polling error: " + e.getMessage());
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }).start();
    }

    private void queueCustomerBill(JSONObject billData) {
        try {
            // Prepare print data with low priority
            JSONObject printData = new JSONObject();
            printData.put("type", "CUSTOMER_BILL");
            printData.put("priority", 2); // LOW PRIORITY

            // Copy all bill data
            printData.put("paymentId", billData.getString("paymentId"));
            printData.put("tokenNumber", billData.getString("tokenNumber"));
            printData.put("amount", billData.getDouble("amount"));
            printData.put("method", billData.optString("method", "ONLINE"));
            printData.put("customerName", billData.optString("customerName", "Guest"));
            printData.put("time", billData.optString("time", ""));
            printData.put("date", billData.optString("date", ""));

            if (billData.has("items")) {
                printData.put("items", billData.getJSONArray("items"));
            }

            // Send to PrintService
            Intent printIntent = new Intent(this, PrintService.class);
            printIntent.setAction(PrintService.ACTION_QUEUE_PRINT_JOB);
            printIntent.putExtra(PrintService.EXTRA_PRINT_DATA, printData.toString());

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(printIntent);
            } else {
                startService(printIntent);
            }

            Log.d(TAG, "✅ Customer bill queued for token #" + billData.getString("tokenNumber"));
            updateNotification("📋 Queued customer bill #" + billData.getString("tokenNumber"));

            // Confirm to server
            confirmPrintQueuedToServer(billData.getString("paymentId"));

        } catch (Exception e) {
            Log.e(TAG, "❌ Error queuing customer bill: " + e.getMessage());
        }
    }

    private void confirmPrintQueuedToServer(String paymentId) {
        new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                String urlString = SERVER_URL + "/api/confirm-print";
                Log.d(TAG, "📤 Confirming queued: " + urlString);

                URL url = new URL(urlString);
                connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setRequestProperty("x-api-key", API_KEY);
                connection.setDoOutput(true);
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);

                JSONObject json = new JSONObject();
                json.put("paymentId", paymentId);

                OutputStream os = connection.getOutputStream();
                os.write(json.toString().getBytes());
                os.flush();
                os.close();

                int responseCode = connection.getResponseCode();
                if (responseCode == HttpURLConnection.HTTP_OK) {
                    Log.d(TAG, "✅ Queued confirmed: " + paymentId);
                } else {
                    Log.w(TAG, "⚠️ Confirm failed: " + responseCode);
                }

            } catch (Exception e) {
                Log.e(TAG, "❌ Confirm error: " + e.getMessage());
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }).start();
    }

    private void sendDashboardUpdate(String eventType, String tokenNumber) {
        Intent intent = new Intent("UPDATE_DASHBOARD");
        intent.putExtra("eventType", eventType);
        intent.putExtra("tokenNumber", tokenNumber);
        LocalBroadcastManager.getInstance(this).sendBroadcast(intent);
        Log.d(TAG, "📊 Dashboard update sent: " + eventType + " - Token: " + tokenNumber);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        Log.d(TAG, "=== SERVICE DESTROYED ===");

        isRunning = false;

        if (pollHandler != null && pollRunnable != null) {
            pollHandler.removeCallbacks(pollRunnable);
        }

        // Remove TTS handler callbacks
        if (ttsHandler != null) {
            ttsHandler.removeCallbacks(batchAnnouncementRunnable);
        }

        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }

        // Shutdown TTS
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            Log.d(TAG, "✅ TTS: Shutdown complete");
        }

        Log.d(TAG, "Service cleanup complete");
    }
}