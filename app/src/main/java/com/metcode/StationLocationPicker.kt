package com.metcode

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import java.util.Locale

/**
 * Foreground station lookup matching MainActivity's GPS rules: fused high accuracy first, native GPS fallback,
 * 75 m acceptance, 60 second timeout, and the same provincial-center 25 km / ordinary 10 km decision.
 */
data class StationSuggestion(
    val stationIndex: Int,
    val distanceKm: Double,
    val allowedRadiusKm: Double
)

/** Shared nearest-station algorithm used by both the first-run picker and MainActivity. */
object StationLocationMath {
    fun find(location: Location): StationSuggestion? {
        val nearestIndex = StationData.names.indices.minByOrNull { index ->
            distanceKm(location.latitude, location.longitude, StationData.latN[index], StationData.lonE[index])
        } ?: return null
        val distanceKm = distanceKm(
            location.latitude, location.longitude,
            StationData.latN[nearestIndex], StationData.lonE[nearestIndex]
        )
        val provincialCenters = StationData.provinceCenterIcao.distinct()
            .filter { it.isNotBlank() }
            .map { StationData.icao.indexOf(it) }
            .filter { it >= 0 }
        val nearestCenterDistanceKm = provincialCenters.minOfOrNull { centerIndex ->
            distanceKm(location.latitude, location.longitude, StationData.latN[centerIndex], StationData.lonE[centerIndex])
        } ?: Double.POSITIVE_INFINITY
        return StationSuggestion(nearestIndex, distanceKm, if (nearestCenterDistanceKm <= 25.0) 25.0 else 10.0)
    }

    private fun distanceKm(latitude1: Double, longitude1: Double, latitude2: Double, longitude2: Double): Double {
        val earthRadiusKm = 6371.0088
        val latDelta = Math.toRadians(latitude2 - latitude1)
        val lonDelta = Math.toRadians(longitude2 - longitude1)
        val a = kotlin.math.sin(latDelta / 2) * kotlin.math.sin(latDelta / 2) +
            kotlin.math.cos(Math.toRadians(latitude1)) * kotlin.math.cos(Math.toRadians(latitude2)) *
            kotlin.math.sin(lonDelta / 2) * kotlin.math.sin(lonDelta / 2)
        return earthRadiusKm * 2 * kotlin.math.atan2(
            kotlin.math.sqrt(a.coerceIn(0.0, 1.0)),
            kotlin.math.sqrt((1.0 - a).coerceIn(0.0, 1.0))
        )
    }
}

class StationLocationPicker(
    private val activity: Activity,
    private val language: () -> String,
    private val onStationSelected: (String) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private var requested = false
    private var settingsPending = false
    private var fusedClient: com.google.android.gms.location.FusedLocationProviderClient? = null
    private var fusedCallback: LocationCallback? = null
    private var gpsManager: LocationManager? = null
    private var gpsListener: LocationListener? = null
    private var bestLocation: Location? = null

    private val timeout = Runnable {
        if (!requested) return@Runnable
        requested = false
        stopUpdates()
        val result = bestLocation
        bestLocation = null
        if (result != null && result.accuracy > 0f && result.accuracy <= 1_500f) {
            showNearestStation(result)
        } else {
            toast("gps_location_failed")
        }
    }

    fun request() {
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            startLookup()
            return
        }
        AlertDialog.Builder(activity)
            .setTitle(text("gps_permission_title"))
            .setMessage(text("gps_permission_message"))
            .setPositiveButton(text("gps_continue")) { _, _ ->
                ActivityCompat.requestPermissions(
                    activity,
                    arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION),
                    PERMISSION_REQUEST
                )
            }
            .setNegativeButton(text("gps_cancel"), null)
            .show()
    }

    fun onRequestPermissionsResult(requestCode: Int) {
        if (requestCode != PERMISSION_REQUEST) return
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        ) startLookup() else toast("gps_permission_denied", true)
    }

    fun onActivityResult(requestCode: Int, resultCode: Int) {
        if (requestCode != SETTINGS_REQUEST) return
        settingsPending = false
        if (resultCode == Activity.RESULT_OK) {
            if (requested) requestFusedUpdates(createRequest())
        } else {
            startGpsLookup()
        }
    }

    fun onPause() {
        if (!settingsPending) {
            requested = false
            stopUpdates()
        }
    }

    fun onDestroy() {
        requested = false
        stopUpdates()
    }

    private fun startLookup() {
        requested = true
        stopUpdates()
        bestLocation = null
        toast("gps_searching")
        val availability = try {
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(activity)
        } catch (_: Exception) {
            ConnectionResult.SERVICE_MISSING
        }
        if (availability == ConnectionResult.SUCCESS) startGoogleLookup() else startGpsLookup()
    }

    private fun createRequest(): LocationRequest =
        LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L)
            .setMinUpdateIntervalMillis(1_000L)
            .setMaxUpdateAgeMillis(15_000L)
            .setDurationMillis(60_000L)
            .setWaitForAccurateLocation(true)
            .build()

    private fun startGoogleLookup() {
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requested = false
            toast("gps_permission_denied", true)
            return
        }
        val request = createRequest()
        val settings = LocationSettingsRequest.Builder().addLocationRequest(request).setAlwaysShow(true).build()
        try {
            LocationServices.getSettingsClient(activity).checkLocationSettings(settings)
                .addOnSuccessListener {
                    if (requested && !activity.isFinishing) requestFusedUpdates(request)
                }
                .addOnFailureListener { error ->
                    if (!requested) return@addOnFailureListener
                    if (error is ResolvableApiException) {
                        try {
                            settingsPending = true
                            error.startResolutionForResult(activity, SETTINGS_REQUEST)
                        } catch (_: Exception) {
                            settingsPending = false
                            startGpsLookup()
                        }
                    } else startGpsLookup()
                }
        } catch (_: SecurityException) {
            startGpsLookup()
        } catch (_: Exception) {
            startGpsLookup()
        }
    }

    private fun requestFusedUpdates(request: LocationRequest) {
        stopUpdates()
        bestLocation = null
        val client = LocationServices.getFusedLocationProviderClient(activity)
        fusedClient = client
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                if (!requested || fusedCallback !== this) return
                result.locations.forEach { location ->
                    val old = bestLocation
                    if (location.accuracy > 0f && (old == null || location.accuracy < old.accuracy)) {
                        bestLocation = Location(location)
                    }
                    if (location.accuracy > 0f && location.accuracy <= 75f) {
                        val accepted = Location(location)
                        requested = false
                        stopUpdates()
                        bestLocation = null
                        showNearestStation(accepted)
                        return
                    }
                }
            }
        }
        fusedCallback = callback
        try {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
                .addOnSuccessListener {
                    if (requested && fusedCallback === callback) {
                        handler.removeCallbacks(timeout)
                        handler.postDelayed(timeout, 60_000L)
                    }
                }
                .addOnFailureListener {
                    if (requested && fusedCallback === callback) startGpsLookup()
                }
        } catch (_: SecurityException) {
            startGpsLookup()
        } catch (_: Exception) {
            startGpsLookup()
        }
    }

    private fun startGpsLookup() {
        if (!requested) return
        stopUpdates()
        val manager = activity.getSystemService(Activity.LOCATION_SERVICE) as LocationManager
        if (!manager.allProviders.contains(LocationManager.GPS_PROVIDER)) {
            requested = false
            toast("gps_not_supported", true)
            return
        }
        if (!manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            requested = false
            AlertDialog.Builder(activity)
                .setTitle(text("gps_location_disabled_title"))
                .setMessage(text("gps_location_disabled_message"))
                .setPositiveButton(text("gps_open_settings")) { _, _ ->
                    activity.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                }
                .setNegativeButton(text("gps_cancel"), null)
                .show()
            return
        }
        gpsManager = manager
        bestLocation = null
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (!requested || gpsListener !== this) return
                val old = bestLocation
                if (location.accuracy > 0f && (old == null || location.accuracy < old.accuracy)) {
                    bestLocation = Location(location)
                }
                if (location.accuracy > 0f && location.accuracy <= 75f) {
                    val accepted = Location(location)
                    requested = false
                    stopUpdates()
                    bestLocation = null
                    showNearestStation(accepted)
                }
            }

            @Suppress("OVERRIDE_DEPRECATION")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) {
                if (requested && gpsListener === this && provider == LocationManager.GPS_PROVIDER) {
                    requested = false
                    stopUpdates()
                    toast("gps_location_disabled_message", true)
                }
            }
        }
        gpsListener = listener
        try {
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, listener)
            if (requested) {
                handler.removeCallbacks(timeout)
                handler.postDelayed(timeout, 60_000L)
            }
        } catch (_: SecurityException) {
            requested = false
            stopUpdates()
            toast("gps_permission_denied", true)
        } catch (_: IllegalArgumentException) {
            requested = false
            stopUpdates()
            toast("gps_location_failed", true)
        }
    }

    private fun stopUpdates() {
        handler.removeCallbacks(timeout)
        fusedCallback?.let { callback ->
            try { fusedClient?.removeLocationUpdates(callback) } catch (_: Exception) {}
        }
        fusedCallback = null
        fusedClient = null
        gpsListener?.let { listener ->
            try { gpsManager?.removeUpdates(listener) } catch (_: Exception) {}
        }
        gpsListener = null
        gpsManager = null
    }

    private fun showNearestStation(location: Location) {
        val suggestion = StationLocationMath.find(location)
        if (suggestion == null) {
            toast("gps_location_failed", true)
            return
        }
        val stationName = StationData.names[suggestion.stationIndex]
        val distanceKm = suggestion.distanceKm
        val radius = suggestion.allowedRadiusKm
        val within = distanceKm <= radius
        val name = stationNameOnly(stationName)
        val message = if (language() == "fa") {
            if (within) "$name\nفاصله ایستگاه تا موقعیت شما: ${String.format(Locale.US, "%.1f", distanceKm)} کیلومتر\nشعاع مجاز: ${String.format(Locale.US, "%.0f", radius)} کیلومتر\n\nاین ایستگاه انتخاب شود؟"
            else "نزدیک‌ترین ایستگاه: $name\nفاصله تا موقعیت شما: ${String.format(Locale.US, "%.1f", distanceKm)} کیلومتر\nشعاع مجاز: ${String.format(Locale.US, "%.0f", radius)} کیلومتر\n\nایستگاه خارج از محدوده است. با وجود فاصله انتخاب شود؟"
        } else {
            if (within) "Station: $name\nDistance from station to your location: ${String.format(Locale.US, "%.1f", distanceKm)} km\nAllowed radius: ${String.format(Locale.US, "%.0f", radius)} km\n\nSelect this station?"
            else "Nearest station: $name\nDistance from station to your location: ${String.format(Locale.US, "%.1f", distanceKm)} km\nAllowed radius: ${String.format(Locale.US, "%.0f", radius)} km\n\nThis station is outside the allowed radius. Select it anyway?"
        }
        AlertDialog.Builder(activity)
            .setTitle(text(if (within) "gps_station_result_title" else "gps_station_outside_title"))
            .setMessage(message)
            .setPositiveButton(text(if (within) "gps_choose_station" else "gps_choose_anyway")) { _, _ -> onStationSelected(stationName) }
            .setNegativeButton(text("gps_cancel"), null)
            .show()
    }

    private fun stationNameOnly(name: String): String {
        val i = StationData.names.indexOf(name)
        val wmo = StationData.wmo.getOrNull(i)?.takeIf { it.isNotBlank() } ?: return name
        val suffix = " - $wmo"
        return if (name.endsWith(suffix)) name.dropLast(suffix.length) else name
    }

    private fun toast(key: String, long: Boolean = false) =
        Toast.makeText(activity, text(key), if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()

    private fun text(key: String): String {
        val fa = language() == "fa"
        return when (key) {
            "gps_permission_title" -> if (fa) "مکان‌یابی ایستگاه" else "Locate station"
            "gps_permission_message" -> if (fa) "در دستگاه‌های دارای Google Play، موقعیت برای یافتن نزدیک‌ترین ایستگاه با سرویس مکان‌یابی گوگل و حسگرهای دستگاه پردازش می‌شود؛ در غیر این صورت از GPS داخلی استفاده می‌شود. هواکد مختصات را در سرور خود ذخیره یا ارسال نمی‌کند؛ سرویس گوگل ممکن است برای تعیین موقعیت از اطلاعات Wi-Fi و شبکهٔ مخابراتی استفاده کند." else "On devices with Google Play services, your location is processed by Google's location service and device sensors to find the nearest station; otherwise, the phone's built-in GPS is used. MetCode does not store or send your coordinates to its own server; Google services may use Wi-Fi and mobile network information to estimate your location."
            "gps_continue" -> if (fa) "ادامه" else "Continue"
            "gps_cancel" -> if (fa) "انصراف" else "Cancel"
            "gps_permission_denied" -> if (fa) "اجازهٔ موقعیت دقیق داده نشد. برای استفاده از GPS باید این مجوز را فعال کنید." else "Precise location permission was not granted. Enable it to use GPS."
            "gps_location_disabled_title" -> if (fa) "موقعیت‌یابی خاموش است" else "Location is turned off"
            "gps_not_supported" -> if (fa) "این دستگاه از مکان‌یابی GPS پشتیبانی نمی‌کند؛ می‌توانید ایستگاه را دستی انتخاب کنید." else "This device does not support GPS location. You can still select a station manually."
            "gps_location_disabled_message" -> if (fa) "برای پیدا کردن ایستگاه، موقعیت مکانی گوشی را روشن کنید." else "Turn on your phone's location setting to find the nearest station."
            "gps_open_settings" -> if (fa) "باز کردن تنظیمات" else "Open settings"
            "gps_searching" -> if (fa) "در حال دریافت موقعیت مکانی..." else "Getting your device location..."
            "gps_location_failed" -> if (fa) "در ۶۰ ثانیه موقعیت دقیق و قابل‌استفاده دریافت نشد. در فضای باز دوباره تلاش کنید." else "No accurate, usable location was received within 60 seconds. Please try again outdoors."
            "gps_station_result_title" -> if (fa) "نزدیک‌ترین ایستگاه" else "Nearest station"
            "gps_station_outside_title" -> if (fa) "ایستگاه در محدوده یافت نشد" else "No station within range"
            "gps_choose_station" -> if (fa) "انتخاب ایستگاه" else "Select station"
            "gps_choose_anyway" -> if (fa) "انتخاب با وجود فاصله" else "Select anyway"
            else -> key
        }
    }

    companion object {
        private const val PERMISSION_REQUEST = 40827
        private const val SETTINGS_REQUEST = 40828
    }
}
