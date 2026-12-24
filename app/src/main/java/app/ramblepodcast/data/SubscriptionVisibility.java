package app.ramblepodcast.data;

import org.json.JSONException;
import org.json.JSONObject;

/** One subscription can appear on the phone, in the car, on both, or neither. */
public final class SubscriptionVisibility {
    public enum Surface {
        PHONE,
        CAR
    }

    public final boolean phone, car;

    public SubscriptionVisibility(boolean phone, boolean car) {
        this.phone = phone;
        this.car = car;
    }

    public boolean any() {
        return phone || car;
    }

    public boolean enabled(Surface surface) {
        return surface == Surface.CAR ? car : phone;
    }

    public SubscriptionVisibility with(Surface surface, boolean active) {
        return surface == Surface.CAR
                ? new SubscriptionVisibility(phone, active)
                : new SubscriptionVisibility(active, car);
    }

    public static SubscriptionVisibility read(JSONObject record, boolean defaultActive)
            throws JSONException {
        boolean old = record.has("active") ? record.getBoolean("active") : defaultActive;
        return new SubscriptionVisibility(
                record.has("phoneActive") ? record.getBoolean("phoneActive") : old,
                record.has("carActive") ? record.getBoolean("carActive") : old);
    }

    public JSONObject write(JSONObject record) throws JSONException {
        // Old backups and installations understand the union of both surfaces.
        return record.put("active", any()).put("phoneActive", phone).put("carActive", car);
    }
}
