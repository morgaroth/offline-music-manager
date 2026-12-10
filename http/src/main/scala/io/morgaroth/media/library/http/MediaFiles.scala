package io.morgaroth.media.library.http

import io.morgaroth.media.library.storage.{MediaType, Track}

import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** Locates the file produced by the fetcher for a track, so the web UI can
  * serve it back to the browser as a download.
  *
  * The fetcher writes one copy per playlist under `<outputDir>/<playlist>/`:
  *   - music -> `<title> - <artist>.mp3`
  *   - video -> `<title> - <artist>.mkv` (older versions may have produced mp4)
  *
  * Lookup mirrors that layout, also checks the output root (pre-playlist
  * layouts) and existing immediate subdirectories (a playlist renamed after the
  * fetch). Every resolved path is canonicalized and must stay inside the
  * configured media directory.
  */
object MediaFiles:

  final case class FetchedFile(file: File):
    def fileName: String = file.getName
    def size: Long = file.length()

  def find(track: Track, config: ServerConfig): Option[FetchedFile] =
    try
      val base = mediaRoot(track.mediaType, config)
      val baseCanonical = base.getCanonicalFile
      val names = candidateNames(track)
      val dirs = candidateDirs(base, track.playlists).map(_.getCanonicalFile).distinct

      names.iterator
        .flatMap(name => dirs.iterator.map(dir => File(dir, name).getCanonicalFile))
        .find(file => isInside(file, baseCanonical) && file.isFile)
        .map(FetchedFile(_))
    catch
      case scala.util.control.NonFatal(_) => None

  private def mediaRoot(mediaType: MediaType, config: ServerConfig): File =
    mediaType match
      case MediaType.Video => config.videoOutputDir
      case MediaType.Music => config.outputDir

  private def candidateNames(track: Track): Vector[String] =
    val rawBase = s"${track.title} - ${track.artist}"
    track.mediaType match
      case MediaType.Music =>
        val rawName = s"$rawBase.mp3"
        Vector(rawName, sanitizeFileName(rawName)).distinct
      case MediaType.Video =>
        val videoName = sanitizeFileName(rawBase.trim.stripSuffix("-").trim)
        Vector(s"$videoName.mkv", s"$videoName.mp4").distinct

  /** Expected playlist folders first, then the root (legacy), then any other
    * existing playlist folder (playlist was renamed after the fetch).
    */
  private def candidateDirs(base: File, playlists: Set[String]): Vector[File] =
    val expected = playlists.toVector.filter(_.nonEmpty).map(p => File(base, p))
    val existing = Option(base.listFiles).toVector.flatten.filter(_.isDirectory).toVector
    (expected :+ base).distinct ++ existing

  private def isInside(file: File, base: File): Boolean =
    file.toPath.startsWith(base.toPath)

  /** Same rule as ZIOFetcher.sanitizeFileName, kept here to locate files the
    * fetcher named before writing them.
    */
  private def sanitizeFileName(s: String): String =
    s.replaceAll("""[/\\:*?"<>|]""", "_").trim

  /** RFC 6266 header with an ASCII fallback plus UTF-8 filename for browsers
    * that support it (track names routinely contain Polish diacritics).
    */
  def contentDisposition(fileName: String): String =
    val clean = fileName.filter(c => c >= ' ' && c != '\u007f')
    val ascii = clean.map(c => if c <= '~' && c != '"' && c != '\\' then c else '_')
    val encoded = URLEncoder.encode(clean, StandardCharsets.UTF_8).replace("+", "%20")
    s"""attachment; filename="$ascii"; filename*=UTF-8''$encoded"""
