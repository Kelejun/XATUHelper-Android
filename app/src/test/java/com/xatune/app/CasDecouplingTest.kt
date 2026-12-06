package com.xatune.app

import com.xatune.app.data.SchoolNetwork
import com.xatune.app.data.SchoolUrls
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CasDecouplingTest {

    @Test
    fun loginUrlIsDecoupledFromEams() {
        assertEquals("https://authserver.xatu.edu.cn/authserver/login", SchoolUrls.login)
        assertEquals(
            "http://jwgl2018.xatu.edu.cn/eams/homeExt.action",
            SchoolUrls.eamsLogin.toHttpUrl().queryParameter("service")
        )
        assertEquals(
            "http://jwgl2018.xatu.edu.cn/eams/homeExt.action",
            com.xatune.app.data.CasHttps.upgrade("https://jwgl2018.xatu.edu.cn/eams/homeExt.action")
        )
    }

    @Test
    fun authenticatedLandingRecognizesCasHomeAndBusinessHost() {
        assertTrue(
            SchoolNetwork.isAuthenticatedLanding(
                url = "https://authserver.xatu.edu.cn/authserver/index.do",
                html = "<html><body>个人中心</body></html>",
                hasCasCookie = true
            )
        )
        assertFalse(
            SchoolNetwork.isAuthenticatedLanding(
                url = "https://authserver.xatu.edu.cn/authserver/login",
                html = "<input id=\"pwdEncryptSalt\" value=\"1234567890123456\" />",
                hasCasCookie = true
            )
        )
        assertTrue(
            SchoolNetwork.isAuthenticatedLanding(
                url = "https://ywtb.xatu.edu.cn/home",
                html = "<html><body>一网通办</body></html>",
                hasCasCookie = false
            )
        )
    }

    @Test
    fun applicationAccessDeniedMatchesGraduateHintsWithoutFalsePositives() {
        assertTrue(SchoolNetwork.isApplicationAccessDenied("<html><body>很抱歉，您无权限访问该应用</body></html>"))
        assertTrue(SchoolNetwork.isApplicationAccessDenied("<html><body><p>您没有访问该应用的权限</p></body></html>"))
        assertTrue(SchoolNetwork.isApplicationAccessDenied("<html><body>当前账号未授权访问此服务</body></html>"))
        assertFalse(SchoolNetwork.isApplicationAccessDenied("<form action=\"loginExt.action\"><input name=\"password\"></form>"))
        assertFalse(SchoolNetwork.isApplicationAccessDenied("<html><body>树维教务系统首页 欢迎同学</body></html>"))
    }
}
