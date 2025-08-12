package com.example.python_app

import android.os.Bundle
import android.util.Log
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(this))
        }


        val py = Python.getInstance()
        val aiola = py.getModule("aiola")
        val aiolaClient = aiola.get("AiolaClient")


//        val audioBytes: ByteArray = "YOUR_AUDIO_BYTES".toByteArray()
//        val result = aiola.callAttr("transcribe_audio", client, audioBytes).toString()

//        Log.d("AiolaResult", result)


    }
}