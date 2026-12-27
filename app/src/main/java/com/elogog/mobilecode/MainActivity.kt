package com.elogog.mobilecode

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.elogog.mobilecode.agent.MobileCodeViewModel
import com.elogog.mobilecode.ui.MobileCodeApp
import com.elogog.mobilecode.ui.theme.MobileCodeTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MobileCodeViewModel by viewModels()

    private val openProjectTree = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.addProject(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MobileCodeTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    MobileCodeApp(
                        viewModel = viewModel,
                        onPickProject = { openProjectTree.launch(null) }
                    )
                }
            }
        }
    }
}
