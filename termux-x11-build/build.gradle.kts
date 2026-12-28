import ai.antigem.build.ReleaseConfig
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

plugins {
    alias(libs.plugins.android.library)
}

private val releaseConfig = ReleaseConfig(project)
private val lorieMain = rootProject.file("termux-x11/lorie/src/main")
private val cmakeFile = lorieMain.resolve("cpp/CMakeLists.txt")
check(cmakeFile.isFile) {
    "Termux:X11 sources are missing. Run git submodule update --init --recursive termux-x11."
}

private val generatedJavaDirFile = layout.buildDirectory.dir("generated/lorieJava").get().asFile
private val generatedResDirFile = layout.buildDirectory.dir("generated/lorieRes").get().asFile

val generateX11Prefs by tasks.registering {
    val prefsXmlFile = lorieMain.resolve("res/xml/preferences.xml")
    val outDirFile = generatedJavaDirFile
    val outFileTarget = outDirFile.resolve("com/termux/x11/Prefs.java")
    inputs.file(prefsXmlFile)
    outputs.dir(outDirFile)
    doLast {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
        val doc = factory.newDocumentBuilder().parse(prefsXmlFile)
        val nodes = doc.documentElement.getElementsByTagName("*")
        data class PrefDef(val type: String, val key: String, val defVal: String, val entries: String = "", val values: String = "")
        val prefs = mutableListOf<PrefDef>()
        for (i in 0 until nodes.length) {
            val node = nodes.item(i) as? Element ?: continue
            val key = node.getAttribute("app:key")
            val defVal = node.getAttribute("app:defaultValue")
            when (node.nodeName) {
                "EditTextPreference" -> if (key != "extra_keys_config") prefs += PrefDef("String", key, defVal)
                "SeekBarPreference" -> prefs += PrefDef("Int", key, defVal)
                "SwitchPreferenceCompat" -> prefs += PrefDef("Boolean", key, defVal)
                "ListPreference" -> {
                    val entries = node.getAttribute("app:entries")
                    val values = node.getAttribute("app:entryValues")
                    prefs += PrefDef(
                        "List",
                        key,
                        defVal,
                        entries.removePrefix("@array/"),
                        values.removePrefix("@array/")
                    )
                }
            }
        }

        outFileTarget.parentFile.mkdirs()
        val sb = StringBuilder()
        sb.appendLine("package com.termux.x11;")
        sb.appendLine("import java.util.HashMap;")
        sb.appendLine("import android.content.Context;")
        sb.appendLine("import android.content.SharedPreferences;")
        sb.appendLine("import com.termux.x11.utils.TermuxX11ExtraKeys;")
        sb.appendLine()
        sb.appendLine("public class Prefs extends LoriePreferences.PrefsProto {")
        prefs.forEach {
            when (it.type) {
                "Int", "Boolean" -> sb.appendLine("  public final ${it.type}Preference ${it.key} = new ${it.type}Preference(\"${it.key}\", ${it.defVal});")
                "String" -> sb.appendLine("  public final StringPreference ${it.key} = new StringPreference(\"${it.key}\", \"${it.defVal}\");")
                "List" -> sb.appendLine("  public final ListPreference ${it.key} = new ListPreference(\"${it.key}\", \"${it.defVal}\", R.array.${it.entries}, R.array.${it.values});")
            }
        }
        sb.appendLine("  public final StringPreference extra_keys_config = new StringPreference(\"extra_keys_config\", TermuxX11ExtraKeys.DEFAULT_IVALUE_EXTRA_KEYS);")
        sb.appendLine("  public final HashMap<String, Preference> keys = new HashMap<>() {{")
        prefs.forEach { sb.appendLine("    put(\"${it.key}\", ${it.key});") }
        sb.appendLine("    put(\"extra_keys_config\", extra_keys_config);")
        sb.appendLine("  }};")
        sb.appendLine()
        sb.appendLine("  public Prefs() {}")
        sb.appendLine()
        sb.appendLine("  @Override")
        sb.appendLine("  public void attach(Context ctx, SharedPreferences preferences) {")
        sb.appendLine("    super.attach(ctx, preferences);")
        sb.appendLine("    Object legacyKeepScreenOn = preferences.getAll().get(\"keepScreenOn\");")
        sb.appendLine("    if (legacyKeepScreenOn instanceof Boolean && !preferences.contains(\"screenIdleTimeout\"))")
        sb.appendLine("      preferences.edit().putString(\"screenIdleTimeout\", (Boolean) legacyKeepScreenOn ? \"never\" : \"system\").commit();")
        sb.appendLine("  }")
        sb.appendLine("}")
        outFileTarget.writeText(sb.toString())
    }
}

val generateX11Shortcuts by tasks.registering {
    val tplFile = lorieMain.resolve("templates/xml/shortcuts.xml")
    val outDirFile = generatedResDirFile
    val outFileTarget = outDirFile.resolve("xml/lorie_shortcuts.xml")
    val releaseAppId = releaseConfig.appId("release")
    inputs.file(tplFile)
    outputs.dir(outDirFile)
    doLast {
        outFileTarget.parentFile.mkdirs()
        outFileTarget.writeText(tplFile.readText().replace("@@APPLICATION_ID@@", releaseAppId))
    }
}

tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(generateX11Prefs, generateX11Shortcuts)
}

android {
    namespace = "com.termux.x11"
    compileSdk = 37
    ndkVersion = libs.versions.androidNdk.get()

    defaultConfig {
        minSdk = 24
        buildConfigField("String", "VERSION_NAME", "\"1.03.01-inapp\"")
        buildConfigField("String", "COMMIT", "\"openagent\"")

        ndk {
            abiFilters += if (releaseConfig.isX86) listOf("x86_64") else listOf("arm64-v8a", "armeabi-v7a")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON")
            }
        }
        consumerProguardFiles(lorieMain.parentFile.parentFile.resolve("proguard-rules.pro"))
    }

    buildTypes.configureEach {
        val hostId = releaseConfig.appId(name)
        buildConfigField("String", "APPLICATION_ID", "\"$hostId\"")
    }

    buildFeatures {
        aidl = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_9
        targetCompatibility = JavaVersion.VERSION_1_9
    }

    externalNativeBuild {
        cmake {
            path = cmakeFile
        }
    }

    sourceSets {
        named("main") {
            manifest.srcFile(layout.projectDirectory.file("src/main/AndroidManifest.xml"))
            java.srcDirs(lorieMain.resolve("java"), generatedJavaDirFile)
            res.srcDirs(lorieMain.resolve("res"), generatedResDirFile)
            aidl.srcDir(lorieMain.resolve("aidl"))
        }
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.10.0")
    implementation("androidx.preference:preference:1.2.1")
    compileOnly(project(":termux-x11-stub"))
}
