package com.example.isekiparcom

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.isekiparcom.ui.BearingKbcScreen
import com.example.isekiparcom.ui.BearingKoyoScreen
import com.example.isekiparcom.ui.BearingShaftScreen
import com.example.isekiparcom.ui.BearingMetalScreen
import com.example.isekiparcom.ui.DashboardScreen
import com.example.isekiparcom.ui.RecordListShaftGcScreen
import com.example.isekiparcom.ui.JointUniversalScreen
import com.example.isekiparcom.ui.RecordListBearingKbcScreen
import com.example.isekiparcom.ui.RecordListBearingKoyoScreen
import com.example.isekiparcom.ui.RecordListJointUniversalScreen
import com.example.isekiparcom.ui.RecordListRingSynchronizerScreen
import com.example.isekiparcom.ui.RingSynchronizerScreen
import com.example.isekiparcom.ui.theme.IsekiParcomTheme
import com.example.isekiparcom.ui.ShaftGcScreenV2
import org.opencv.android.OpenCVLoader
import android.util.Log
import android.widget.Toast
import com.example.isekiparcom.ui.ShaftGcScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        if (!OpenCVLoader.initDebug()) {
            Log.e("OpenCV", "Unable to load OpenCV!")
            Toast.makeText(this, "Gagal memuat modul OpenCV!", Toast.LENGTH_LONG).show()
        } else {
            Log.d("OpenCV", "OpenCV loaded successfully!")
        }

        setContent {
            IsekiParcomTheme {
                IsekiParcomApp()
            }
        }
    }
}

@Composable
fun IsekiParcomApp() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = "dashboard") {
        composable("dashboard") { DashboardScreen(navController) }
        composable("shaft_gc") { ShaftGcScreen(navController) }
        composable("record_list_shaft_gc") { RecordListShaftGcScreen(navController) }
        composable("ring_synchronizer") { RingSynchronizerScreen(navController) }
        composable("record_list_ring") { RecordListRingSynchronizerScreen(navController) }
        composable("bearing_kbc") { BearingKbcScreen(navController) }
        composable("record_list_bearing_kbc") { RecordListBearingKbcScreen(navController) }
        composable("bearing_koyo") { BearingKoyoScreen(navController) }
        composable("record_list_bearing_koyo") { RecordListBearingKoyoScreen(navController) }
        composable("bearing_shaft") { BearingShaftScreen(navController) }
        composable("bearing_metal") { BearingMetalScreen(navController) }
        composable("joint_universal") { JointUniversalScreen(navController) }
        composable("record_list_joint") { RecordListJointUniversalScreen(navController) }
    }

}