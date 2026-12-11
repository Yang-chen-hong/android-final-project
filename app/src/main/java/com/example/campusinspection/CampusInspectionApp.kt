package com.example.campusinspection

import android.app.Application
import com.amap.api.maps.MapsInitializer

class CampusInspectionApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // 高德地图合规要求：声明隐私政策展示并同意后，才能初始化地图
        MapsInitializer.updatePrivacyShow(this, true, true)
        MapsInitializer.updatePrivacyAgree(this, true)
    }
}
