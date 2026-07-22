package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.ModelStatus
import com.example.ui.ChatScreen
import com.example.ui.ChatViewModel
import com.example.ui.ModelSettingsScreen
import com.example.ui.Screen
import com.example.ui.theme.LocalLlmTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LocalLlmTheme {
                MainAppScreen()
            }
        }
    }
}

@Composable
fun MainAppScreen(viewModel: ChatViewModel = viewModel()) {
    val currentScreen by viewModel.currentScreen.collectAsState()
    val modelStatus by viewModel.modelStatus.collectAsState()

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            NavigationBar(
                modifier = Modifier.testTag("main_navigation_bar")
            ) {
                NavigationBarItem(
                    selected = currentScreen == Screen.CHAT,
                    onClick = { viewModel.setScreen(Screen.CHAT) },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (modelStatus is ModelStatus.ActiveReady) {
                                    Badge()
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Chat,
                                contentDescription = "Chat"
                            )
                        }
                    },
                    label = { Text("Chat") },
                    modifier = Modifier.testTag("nav_chat_item")
                )

                NavigationBarItem(
                    selected = currentScreen == Screen.SETTINGS,
                    onClick = { viewModel.setScreen(Screen.SETTINGS) },
                    icon = {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Settings"
                        )
                    },
                    label = { Text("Model Settings") },
                    modifier = Modifier.testTag("nav_settings_item")
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            AnimatedContent(
                targetState = currentScreen,
                transitionSpec = {
                    fadeIn() togetherWith fadeOut()
                },
                label = "ScreenTransition"
            ) { screen ->
                when (screen) {
                    Screen.SETTINGS -> {
                        ModelSettingsScreen(
                            viewModel = viewModel,
                            onNavigateToChat = { viewModel.setScreen(Screen.CHAT) }
                        )
                    }

                    Screen.CHAT -> {
                        ChatScreen(
                            viewModel = viewModel,
                            onNavigateToSettings = { viewModel.setScreen(Screen.SETTINGS) }
                        )
                    }
                }
            }
        }
    }
}
