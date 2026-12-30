package com.karrar.gitbuilder

val LANGS = listOf("Kotlin", "Java", "Flutter", "HTML")

fun template(lang: String, name: String, id: String): Map<String, ByteArray> {
    val f = mutableMapOf<String, String>()
    if (lang == "Flutter") {
        f["pubspec.yaml"] = "name: app\nversion: 1.0.0+1\nenvironment:\n  sdk: ^3.0.0\ndependencies:\n  flutter:\n    sdk: flutter\nflutter:\n  uses-material-design: true\n"
        f["lib/main.dart"] = "import 'package:flutter/material.dart';\nvoid main() => runApp(const MaterialApp(home: Scaffold(body: Center(child: Text('$name')))));\n"
    } else {
        val kt = lang == "Kotlin"
        val plugin = if (kt) "id 'org.jetbrains.kotlin.android' version '2.0.20'" else ""
        val jvm = if (kt) "kotlinOptions { jvmTarget = '17' }" else ""
        f["settings.gradle"] = "pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\ndependencyResolutionManagement { repositories { google(); mavenCentral() } }\ninclude ':app'\n"
        f["app/build.gradle"] = """
plugins {
    id 'com.android.application' version '8.5.2'
    $plugin
}
android {
    namespace '$id'
    compileSdk 34
    defaultConfig {
        applicationId '$id'
        minSdk 24
        targetSdk 34
        versionCode((System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInteger())
        versionName "1.0"
    }
    compileOptions { sourceCompatibility JavaVersion.VERSION_17; targetCompatibility JavaVersion.VERSION_17 }
    $jvm
}
"""
        f["app/src/main/AndroidManifest.xml"] = """<manifest xmlns:android="http://schemas.android.com/apk/res/android">
<uses-permission android:name="android.permission.INTERNET"/>
<application android:label="$name">
<activity android:name=".MainActivity" android:exported="true">
<intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter>
</activity></application></manifest>
"""
        val dir = "app/src/main/java/" + id.replace('.', '/')
        val web = "file:///android_asset/index.html"
        if (kt) f["$dir/MainActivity.kt"] = """package $id
import android.app.Activity
import android.os.Bundle
import android.widget.TextView
class MainActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContentView(TextView(this).apply { text = "$name"; textSize = 24f })
    }
}
""" else {
            val view = if (lang == "HTML") "android.webkit.WebView v = new android.webkit.WebView(this); v.getSettings().setJavaScriptEnabled(true); v.loadUrl(\"$web\");"
                else "android.widget.TextView v = new android.widget.TextView(this); v.setText(\"$name\");"
            f["$dir/MainActivity.java"] = "package $id;\npublic class MainActivity extends android.app.Activity {\n  @Override protected void onCreate(android.os.Bundle b) {\n    super.onCreate(b);\n    $view\n    setContentView(v);\n  }\n}\n"
            if (lang == "HTML") f["app/src/main/assets/index.html"] = "<meta charset=utf-8><h1>$name</h1>"
        }
    }
    return f.mapValues { it.value.toByteArray() }
}
