package com.example.kalingapp

import android.content.Context
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay

class GPSManager(
    private val context: Context,
    private val activity: AppCompatActivity,
    private val map: MapView,
    private val onFirstFix: (GeoPoint) -> Unit,
    private val onMoved: (GeoPoint) -> Unit
) {

    private val handler = Handler(Looper.getMainLooper())

    private lateinit var myLocationOverlay: MyLocationNewOverlay

    private var lastFixPoint: GeoPoint? = null

    private var lastUpdateTime = 0L
    private val updateInterval = 2000L

    fun setupGPS() {

        val provider = GpsMyLocationProvider(context).apply {
            locationUpdateMinTime = 1000L
            locationUpdateMinDistance = 1f
        }

        myLocationOverlay = MyLocationNewOverlay(provider, map).apply {
            enableMyLocation()
            enableFollowLocation()
            setDrawAccuracyEnabled(true)
        }

        map.overlays.add(myLocationOverlay)
    }

    fun startWatchingGPS() {

        handler.post(object : Runnable {
            override fun run() {

                val locationManager =
                    context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

                val gpsEnabled =
                    locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)

                if (!gpsEnabled) {

                    Log.d("GPS", "GPS disabled")

                    myLocationOverlay.disableMyLocation()

                    handler.postDelayed(this, updateInterval)
                    return
                }

                    // GPS became enabled again
                if (!myLocationOverlay.isMyLocationEnabled) {

                    Log.d("GPS", "Re-enabling GPS overlay")

                    myLocationOverlay.enableMyLocation()
                }

                val location = myLocationOverlay.myLocation

                if (location != null) {

                    val point = GeoPoint(location.latitude, location.longitude)

                    val now = System.currentTimeMillis()

                    // 🚨 throttle updates (prevents routing spam)
                    if (now - lastUpdateTime >= updateInterval) {

                        lastUpdateTime = now

                        if (lastFixPoint == null) {
                            lastFixPoint = point
                            onFirstFix(point)
                        } else {
                            onMoved(point)
                        }
                    }

                } else {
                    Log.d("GPS", "Waiting fix...")
                }

                handler.postDelayed(this, updateInterval)
            }
        })
    }

    fun onResume() {
        if (::myLocationOverlay.isInitialized) {
            myLocationOverlay.enableMyLocation()
        }
    }

    fun onPause() {
        if (::myLocationOverlay.isInitialized) {
            myLocationOverlay.disableMyLocation()
        }
    }
}