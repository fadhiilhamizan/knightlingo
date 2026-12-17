package io.github.swarnimbandekar.knightlingo;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Settings → Save a debug capture: the board as captured (PNG) and what vision and the tracker made
 * of it (JSON), saved to Downloads/knightlingo-captures. The JSON has the same shape as the
 * extension's debug capture, so extension/scripts/import-capture.mjs turns it into a test fixture.
 * Nothing leaves the phone: the player shares the files if they want to.
 */
final class DebugCapture {
    private DebugCapture() {}

    static final String FOLDER = Environment.DIRECTORY_DOWNLOADS + "/knightlingo-captures";
    private static final double MARGIN = 0.06;

    /** The board with a small margin around it, or the whole frame when no board was found. */
    static Bitmap crop(BoardVision.Frame frame, BoardVision.Observation board) {
        int x = 0, y = 0, width = frame.width(), height = frame.height();
        if (board != null) {
            int margin = (int) Math.round(board.size() * MARGIN);
            x = Math.max(0, board.left() - margin);
            y = Math.max(0, board.top() - margin);
            width = Math.min(frame.width(), board.left() + board.size() + margin) - x;
            height = Math.min(frame.height(), board.top() + board.size() + margin) - y;
        }
        int[] pixels = new int[width * height];
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) pixels[row * width + col] = 0xff000000 | frame.rgb(x + col, y + row);
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888);
    }

    /** The capture's report, as the extension writes it. */
    static JSONObject report(Bitmap image, BoardVision.Observation board, String visionIssue, boolean whiteBottom, String sideSource,
                             String trackerEvent, String fen, String version, long when) throws JSONException {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        image.compress(Bitmap.CompressFormat.PNG, 100, png);
        JSONObject vision = new JSONObject().put("issue", visionIssue == null ? JSONObject.NULL : visionIssue);
        if (board != null) {
            vision.put("observation", new JSONObject().put("left", board.left()).put("top", board.top()).put("size", board.size())
                    .put("error", board.error()).put("uncertain", Long.bitCount(board.uncertain()))
                    .put("placementWhiteBottom", board.placement(true)).put("placementBlackBottom", board.placement(false)));
        }
        return new JSONObject()
                .put("label", "android " + version)
                .put("capturedAt", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).format(new Date(when)))
                .put("source", "android")
                .put("images", new JSONObject().put("board", "data:image/png;base64," + Base64.encodeToString(png.toByteArray(), Base64.NO_WRAP)))
                .put("vision", vision)
                .put("tracker", new JSONObject().put("whiteBottom", whiteBottom).put("sideSource", sideSource == null ? JSONObject.NULL : sideSource)
                        .put("lastEvent", trackerEvent).put("fen", fen == null ? JSONObject.NULL : fen));
    }

    /** Saves the PNG and the JSON to Downloads/knightlingo-captures; returns the JSON's file name. */
    static String save(ContentResolver resolver, Bitmap image, JSONObject report, long when) throws IOException {
        String name = "knightlingo-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date(when));
        try (OutputStream out = open(resolver, name + ".png", "image/png")) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        try (OutputStream out = open(resolver, name + ".json", "application/json")) {
            out.write(report.toString(1).getBytes(StandardCharsets.UTF_8));
        } catch (JSONException error) {
            throw new IOException(error);
        }
        return name + ".json";
    }

    private static OutputStream open(ContentResolver resolver, String name, String type) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, type);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER);
        Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        OutputStream out = uri == null ? null : resolver.openOutputStream(uri);
        if (out == null) throw new IOException("Downloads is not available");
        return out;
    }
}
