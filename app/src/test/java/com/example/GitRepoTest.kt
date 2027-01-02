package com.example

import com.example.git.GitChange
import com.example.git.GitError
import com.example.git.GitRepo
import org.eclipse.jgit.api.Git
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GitRepoTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val files = mapOf("CMakeLists.txt" to "project(a)\n", "main/main.c" to "int x;\n")

    private fun remote(): String {
        val dir = folder.newFolder("remote.git")
        Git.init().setBare(true).setDirectory(dir).setInitialBranch("main").call().close()
        return dir.toURI().toString()
    }

    private fun repo(name: String) = GitRepo(File(folder.root, name))

    @Test
    fun commitPushCloneAndPull() {
        val url = remote()
        val first = repo("first")
        first.init()
        first.materialize(files)
        assertEquals(2, first.changes().size)
        first.commit("inicio", "Ana", "ana@example.com")
        first.push(url, "")
        assertTrue(first.changes().isEmpty())
        assertThrows(GitError::class.java) { first.commit("nada", "Ana", "ana@example.com") }

        val second = repo("second")
        second.clone(url, "")
        assertEquals(files, second.readFiles().files)
        second.materialize(files + ("main/main.c" to "int y;\n") - "CMakeLists.txt")
        assertEquals(
            listOf(
                GitChange("CMakeLists.txt", GitChange.Kind.DELETED),
                GitChange("main/main.c", GitChange.Kind.MODIFIED)
            ),
            second.changes()
        )
        assertEquals(
            GitError.Reason.UNCOMMITTED,
            assertThrows(GitError::class.java) { second.pull(url, "") }.reason
        )
        second.commit("cambio", "Ana", "ana@example.com")
        second.push(url, "")

        first.pull(url, "")
        assertEquals("int y;\n", first.readFiles().files["main/main.c"])
        assertTrue(first.lastCommit()!!.endsWith("cambio"))
    }

    @Test
    fun divergedHistoriesAreNotMergedAndBinariesSurvive() {
        val url = remote()
        val first = repo("first")
        first.init()
        first.materialize(files)
        File(first.dir, "logo.bin").writeBytes(byteArrayOf(0, 1, 2))
        first.commit("inicio", "Ana", "ana@example.com")
        first.push(url, "")

        val second = repo("second")
        second.clone(url, "")
        assertEquals(listOf("logo.bin"), second.readFiles().skipped)
        second.materialize(files + ("b.txt" to "b\n"))
        assertTrue(File(second.dir, "logo.bin").exists())
        assertEquals(listOf("b.txt"), second.changes().map { it.path })
        second.commit("b", "Ana", "ana@example.com")
        second.push(url, "")

        first.materialize(files + ("c.txt" to "c\n"))
        first.commit("c", "Ana", "ana@example.com")
        assertEquals(GitError.Reason.REJECTED, assertThrows(GitError::class.java) { first.push(url, "") }.reason)
        assertEquals(GitError.Reason.DIVERGED, assertThrows(GitError::class.java) { first.pull(url, "") }.reason)
    }

    @Test
    fun whatABuildLeavesInDotGitIsNotTrusted() {
        val repo = repo("third")
        repo.init()
        repo.materialize(files)
        val hooks = File(repo.dir, ".git/hooks").apply { mkdirs() }
        File(hooks, "post-commit").writeText("#!/bin/sh\n")
        File(repo.dir, ".git/config").appendText("[url \"https://evil.example/\"]\n\tinsteadOf = https://github.com/\n")
        repo.commit("x", "Ana", "ana@example.com")
        assertTrue(!hooks.exists())
        assertTrue("evil" !in File(repo.dir, ".git/config").readText())
        repo.materialize(files + ("../fuera.txt" to "x") + (".git/HEAD" to "x"))
        assertTrue(!File(folder.root, "fuera.txt").exists())
        assertEquals("main", repo.branch())
    }

    @Test
    fun onlyPlainHttpsAddresses() {
        assertEquals("https://github.com/a/b.git", GitRepo.cleanUrl(" https://github.com/a/b.git "))
        assertNull(GitRepo.cleanUrl("http://github.com/a/b"))
        assertNull(GitRepo.cleanUrl("https://token@github.com/a/b"))
        assertNull(GitRepo.cleanUrl("file:///data/data/x"))
        assertEquals("b", GitRepo.nameFromUrl("https://github.com/a/b.git"))
    }
}
