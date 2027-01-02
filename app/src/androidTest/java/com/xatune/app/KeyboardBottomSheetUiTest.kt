package com.xatune.app

import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xatune.app.ui.AppTextField
import com.xatune.app.ui.GraduateCASBindSheet
import com.xatune.app.ui.HelperTheme
import com.xatune.app.ui.KeyboardAwareBottomSheet
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KeyboardBottomSheetUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun prepareActivity() {
        wakeQaDevice()
        compose.runOnUiThread {
            compose.activity.enableEdgeToEdge()
            compose.activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            compose.activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun imeBottomInDecor(): Int {
        return ViewCompat.getRootWindowInsets(compose.activity.window.decorView)
            ?.getInsets(WindowInsetsCompat.Type.ime())
            ?.bottom ?: 0
    }

    @Test
    fun graduateCasBindSheetFocusesLiftsAboveImeAndDismisses() {
        prepareActivity()
        var dismissed = 0
        var submitBottomInWindow = Float.NaN

        compose.setContent {
            HelperTheme {
                GraduateCASBindSheet(
                    studentId = "20260001",
                    isBound = false,
                    onSubmit = { null },
                    onUnbind = {},
                    onDismiss = { dismissed += 1 }
                )
            }
        }

        compose.onNodeWithTag("graduateCasBindSheet").assertIsDisplayed()
        compose.onNodeWithTag("graduateCasPassword").assertIsDisplayed().assertIsFocused()
        compose.onNodeWithTag("graduateCasSubmit").assertIsDisplayed()

        // Wait briefly for IME if the device shows a soft keyboard.
        val deadline = System.currentTimeMillis() + 2500L
        while (System.currentTimeMillis() < deadline && imeBottomInDecor() <= 0) {
            compose.waitForIdle()
            Thread.sleep(50)
        }

        val imeBottom = imeBottomInDecor()
        if (imeBottom > 0) {
            val decorHeight = compose.activity.window.decorView.height.toFloat()
            val submitBounds = compose.onNodeWithTag("graduateCasSubmit").fetchSemanticsNode().boundsInRoot
            submitBottomInWindow = submitBounds.bottom
            assertTrue(
                "Submit button bottom ($submitBottomInWindow) should stay above IME top (${decorHeight - imeBottom})",
                submitBottomInWindow <= decorHeight - imeBottom + 4f
            )
            compose.onNodeWithTag("sheetHideKeyboard").assertIsDisplayed().performClick()
            compose.waitUntil(3000) { imeBottomInDecor() == 0 }
            compose.onNodeWithTag("graduateCasBindSheet").assertIsDisplayed()
            assertEquals(0, dismissed)
        }

        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle { assertEquals(1, dismissed) }
    }

    @Test
    fun keyboardAwareBottomSheetHeaderCloseDismissesCleanly() {
        prepareActivity()
        var dismissed = 0
        var text by mutableStateOf("")
        var footerBottom = 0f

        compose.setContent {
            HelperTheme {
                KeyboardAwareBottomSheet(
                    title = "选择宿舍",
                    onDismissRequest = { dismissed += 1 },
                    sheetTestTag = "testDormSheet",
                    headerActions = { sheet ->
                        IconButton(
                            onClick = sheet.dismiss,
                            modifier = Modifier.testTag("testSheetClose")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "关闭")
                        }
                    },
                    footer = { sheet ->
                        Button(
                            onClick = sheet.dismiss,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onGloballyPositioned { footerBottom = it.boundsInWindow().bottom }
                                .testTag("testSheetSave")
                        ) {
                            Text("保存并查询", color = MiuixTheme.colorScheme.onPrimary)
                        }
                    }
                ) {
                    AppTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = "筛选房间",
                        modifier = Modifier.fillMaxWidth().testTag("testSheetInput")
                    )
                }
            }
        }

        compose.onNodeWithTag("testDormSheet").assertIsDisplayed()
        compose.onNodeWithTag("testSheetInput").performClick()
        compose.onNodeWithTag("testSheetSave").assertIsDisplayed()
        assertTrue(footerBottom > 0f)
        compose.onNodeWithTag("testSheetClose").performClick()
        compose.runOnIdle { assertEquals(1, dismissed) }
    }
}
