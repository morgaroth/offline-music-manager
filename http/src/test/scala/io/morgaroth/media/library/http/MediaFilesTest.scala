package io.morgaroth.media.library.http

import io.morgaroth.media.library.storage.{MediaType, Track, TrackStatus}
import org.scalatest.funsuite.AnyFunSuite

import java.io.File
import java.nio.file.Files

class MediaFilesTest extends AnyFunSuite:

  private def withRoot(testBody: File => Unit): Unit =
    val root = Files.createTempDirectory("media-files-test").toFile
    try testBody(root)
    finally deleteRecursively(root)

  private def config(root: File): ServerConfig =
    ServerConfig(
      port = 0,
      outputDir = File(root, "music"),
      videoOutputDir = File(root, "video"),
      cacheDir = File(root, "cache"),
      downloaderExec = "yt-dlp",
      cookiesFile = None,
      fetchParallelism = 1,
    )

  private def track(title: String, artist: String, playlists: Set[String], mediaType: MediaType = MediaType.Music): Track =
    Track("https://youtu.be/x", title, artist, TrackStatus.Final)
      .copy(playlists = playlists, mediaType = mediaType)

  private def write(base: File, relative: String, content: String = "data"): File =
    val file = File(base, relative)
    Option(file.getParentFile).foreach(_.mkdirs())
    Files.writeString(file.toPath, content)
    file

  test("finds an mp3 in any of the track's playlist folders") {
    withRoot { root =>
      write(File(root, "music"), "kids/Tytuł - Artysta.mp3")

      val found = MediaFiles.find(
        track("Tytuł", "Artysta", Set("all", "kids")),
        config(root),
      )

      assert(found.map(_.fileName).contains("Tytuł - Artysta.mp3"))
      assert(found.exists(_.size == 4))
    }
  }

  test("falls back to the sanitized file name used by the fetcher") {
    withRoot { root =>
      write(File(root, "music"), "all/Tytuł_ - Artysta.mp3")

      val found = MediaFiles.find(
        track("Tytuł/", "Artysta", Set("all")),
        config(root),
      )

      assert(found.map(_.fileName).contains("Tytuł_ - Artysta.mp3"))
    }
  }

  test("finds a video in the video output directory") {
    withRoot { root =>
      write(File(root, "video"), "all/Film - Autor.mkv")

      val found = MediaFiles.find(
        track("Film", "Autor", Set("all"), MediaType.Video),
        config(root),
      )

      assert(found.map(_.fileName).contains("Film - Autor.mkv"))
    }
  }

  test("does not resolve files outside the configured output directory") {
    withRoot { root =>
      val outside = write(root, "outside/Tytuł - Artysta.mp3")

      val found = MediaFiles.find(
        track("Tytuł", "Artysta", Set("../outside")),
        config(root),
      )

      assert(outside.isFile)
      assert(found.isEmpty)
    }
  }

  test("content disposition keeps the UTF-8 name and cannot inject headers") {
    val header = MediaFiles.contentDisposition("Zażółć\r\n gęślą - jaźń.mp3")

    assert(header.startsWith("attachment; filename=\""))
    assert(!header.contains("\r"))
    assert(!header.contains("\n"))
    assert(header.contains("filename*=UTF-8''Za%C5%BC%C3%B3%C5%82%C4%87%20g%C4%99%C5%9Bl%C4%85%20-%20ja%C5%BA%C5%84.mp3"))
  }

  private def deleteRecursively(file: File): Unit =
    if file.isDirectory then Option(file.listFiles).foreach(_.foreach(deleteRecursively))
    file.delete()
