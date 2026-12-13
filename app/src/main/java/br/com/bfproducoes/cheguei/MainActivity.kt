package br.com.bfproducoes.cheguei

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import br.com.bfproducoes.cheguei.ui.navigation.ChegueiNavGraph
import br.com.bfproducoes.cheguei.ui.theme.AppchegueiandroidTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appContainer = (application as ChegueiApplication).container
        setContent {
            AppchegueiandroidTheme {
                ChegueiNavGraph(container = appContainer)
            }
        }
    }
}
