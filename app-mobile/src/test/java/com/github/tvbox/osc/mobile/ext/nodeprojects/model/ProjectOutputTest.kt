package com.github.tvbox.osc.mobile.ext.nodeprojects.model

import com.github.tvbox.osc.mobile.node.projects.api.RuntimeEventKind
import org.junit.Assert.*
import org.junit.Test

class ProjectOutputTest {
    @Test fun npmDownloadProgressOnStderrIsNotAnError() {
        listOf("npm info using npm@10.9.2", "npm http fetch GET 200 https://registry.npmjs.org/dotenv 769ms", "npm warn deprecated old-package")
            .forEach { assertFalse(it, ProjectOutput.isError("npm", RuntimeEventKind.STDERR, it)) }
    }

    @Test fun actualErrorsAndNodeStderrStayVisibleAsErrors() {
        assertTrue(ProjectOutput.isError("npm", RuntimeEventKind.STDERR, "npm error code EACCES"))
        assertTrue(ProjectOutput.isError("npm", RuntimeEventKind.STDERR, "npm ERR! code EACCES"))
        assertTrue(ProjectOutput.isError("Node", RuntimeEventKind.STDERR, "Error: Cannot find package 'dotenv'"))
        assertTrue(ProjectOutput.isError("npm", RuntimeEventKind.ERROR, "进程退出码 1"))
    }
}
