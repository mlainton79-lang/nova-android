package com.mlainton.nova

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.mlainton.nova.ui.theme.NovaTheme

class ApprovalInboxActivity : ComponentActivity() {

    private val viewModel: ApprovalInboxViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NovaTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    ApprovalInboxScreen(
                        state = viewModel.state,
                        approvingIds = viewModel.approvingIds,
                        rejectingIds = viewModel.rejectingIds,
                        approvalError = viewModel.approvalError,
                        rejectionError = viewModel.rejectionError,
                        onRefresh = viewModel::refresh,
                        onApprove = viewModel::approve,
                        onReject = viewModel::reject,
                    )
                }
            }
        }
    }
}
