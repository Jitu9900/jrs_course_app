import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'package:flutter/material.dart';
import 'package:http/http.dart' as http;
import 'package:dio/dio.dart';
import 'package:path_provider/path_provider.dart';
import 'package:media_kit/media_kit.dart';
import 'package:media_kit_video/media_kit_video.dart';
import 'package:syncfusion_flutter_pdfviewer/pdfviewer.dart';
import 'package:ffmpeg_kit_flutter_min_gpl/ffmpeg_kit.dart';
import 'package:ffmpeg_kit_flutter_min_gpl/return_code.dart';
import 'package:shared_preferences/shared_preferences.dart';

const String repoApiUrl =
    'https://api.github.com/repos/Jitu9900/courses-txt/contents';

// Exact headers matched from dl.py to avoid 403/404 on Akamai / Classx CDN
const String kUserAgent =
    'Dalvik/2.1.0 (Linux; U; Android 16; RMX5110 Build/BP2A.250605.015)';
const String kReferer = 'https://player.akamai.net.in/';
const Map<String, String> kStreamHeaders = {
  'Referer': kReferer,
  'User-Agent': kUserAgent,
  'Accept-Encoding': 'identity',
};

final RegExp kTokRe = RegExp(r'edge-cache-token=([^&\s]+)');

String? extractToken(String url) {
  final m = kTokRe.firstMatch(url);
  return m?.group(1);
}

String baseDirOf(String url) {
  final noQuery = url.split('?')[0];
  final idx = noQuery.lastIndexOf('/');
  return idx > 0 ? noQuery.substring(0, idx) : noQuery;
}

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  MediaKit.ensureInitialized();
  runApp(const JrsCourseApp());
}

class JrsCourseApp extends StatelessWidget {
  const JrsCourseApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'JRS Course Player',
      debugShowCheckedModeBanner: false,
      theme: ThemeData.dark(useMaterial3: true).copyWith(
        colorScheme: ColorScheme.fromSeed(
          seedColor: Colors.tealAccent,
          brightness: Brightness.dark,
        ),
        scaffoldBackgroundColor: const Color(0xFF0F1419),
        cardTheme: const CardTheme(
          color: Color(0xFF1A222B),
          elevation: 2,
          margin: EdgeInsets.symmetric(vertical: 6, horizontal: 2),
        ),
      ),
      home: const HomeScreen(),
    );
  }
}

class MediaItem {
  final String course;
  final String subject;
  final String unit;
  final int lectureNo;
  final String title;
  final String url;
  final bool isPdf;

  MediaItem({
    required this.course,
    required this.subject,
    required this.unit,
    required this.lectureNo,
    required this.title,
    required this.url,
    required this.isPdf,
  });

  String get safeFileName {
    final raw = '${course}_$title'
        .replaceAll(RegExp(r'[\\/:*?"<>|]+'), '_')
        .replaceAll(RegExp(r'\s+'), ' ')
        .trim();
    final trimmed = raw.length > 110 ? raw.substring(0, 110) : raw;
    return '$trimmed.${isPdf ? 'pdf' : 'mp4'}';
  }
}

/// Token pool mirroring dl.py logic:
/// - pool[base_dir] = edge-cache-token
/// - pool["*"] = first available edge-cache-token fallback
class TokenPool {
  final Map<String, String> _pool = {};

  void addFromUrl(String url) {
    final tok = extractToken(url);
    if (tok == null || tok.isEmpty) return;
    _pool[baseDirOf(url)] = tok;
    _pool.putIfAbsent('*', () => tok);
  }

  String? tokenFor(String url) {
    return extractToken(url) ?? _pool[baseDirOf(url)] ?? _pool['*'];
  }
}

/// Local loopback HLS proxy so mpv / ExoPlayer NEVER drops
/// edge-cache-token, Referer, User-Agent, or Accept-Encoding on .ts segments.
class LocalHlsProxy {
  HttpServer? _server;
  final Dio _dio = Dio(BaseOptions(
    headers: kStreamHeaders,
    connectTimeout: const Duration(seconds: 30),
    receiveTimeout: const Duration(seconds: 60),
    validateStatus: (s) => s != null && s < 500,
  ));

  String _originalPlaylistUrl = '';
  String _baseUrl = '';
  String? _token;

  Future<String> start(String playlistUrl, TokenPool pool) async {
    _originalPlaylistUrl = playlistUrl;
    _baseUrl = baseDirOf(playlistUrl);
    _token = pool.tokenFor(playlistUrl);

    _server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    _server!.listen(_handleRequest);
    return 'http://127.0.0.1:${_server!.port}/playlist.m3u8';
  }

  Future<void> _handleRequest(HttpRequest req) async {
    try {
      final path = req.uri.path;
      if (path == '/playlist.m3u8') {
        var res = await _dio.get<String>(
          _originalPlaylistUrl,
          options: Options(responseType: ResponseType.plain),
        );
        if (res.statusCode != 200 && _token != null) {
          final noQuery = _originalPlaylistUrl.split('?')[0];
          res = await _dio.get<String>(
            '$noQuery?edge-cache-token=$_token',
            options: Options(responseType: ResponseType.plain),
          );
        }
        if (res.statusCode != 200 || res.data == null) {
          req.response.statusCode = res.statusCode ?? 502;
          await req.response.close();
          return;
        }

        final rewritten = _rewritePlaylist(res.data!);
        req.response.headers.contentType =
            ContentType('application', 'vnd.apple.mpegurl', charset: 'utf-8');
        req.response.write(rewritten);
        await req.response.close();
        return;
      }

      if (path.startsWith('/seg/')) {
        final segName = path.substring('/seg/'.length);
        final upstreamUrl = _token != null
            ? '$_baseUrl/$segName?edge-cache-token=$_token'
            : '$_baseUrl/$segName';

        final res = await _dio.get<List<int>>(
          upstreamUrl,
          options: Options(responseType: ResponseType.bytes),
        );
        req.response.statusCode = res.statusCode ?? 502;
        if (res.data != null) {
          req.response.headers.contentType = ContentType('video', 'mp2t');
          req.response.add(res.data!);
        }
        await req.response.close();
        return;
      }

      req.response.statusCode = HttpStatus.notFound;
      await req.response.close();
    } catch (_) {
      try {
        req.response.statusCode = HttpStatus.badGateway;
        await req.response.close();
      } catch (_) {}
    }
  }

  String _rewritePlaylist(String raw) {
    final port = _server!.port;
    final out = StringBuffer();
    for (final line in raw.split('\n')) {
      final trimmed = line.trim();
      if (trimmed.isEmpty || trimmed.startsWith('#')) {
        out.writeln(line);
      } else {
        final segName = trimmed.split('?')[0].split('/').last;
        out.writeln('http://127.0.0.1:$port/seg/$segName');
      }
    }
    return out.toString();
  }

  Future<void> stop() async {
    await _server?.close(force: true);
    _server = null;
    _dio.close(force: true);
  }
}

class OfflineStore {
  static const String _key = 'offline_files_list';

  static Future<List<String>> getFiles() async {
    final prefs = await SharedPreferences.getInstance();
    final list = prefs.getStringList(_key) ?? [];
    final valid = list.where((p) => File(p).existsSync()).toList();
    if (valid.length != list.length) {
      await prefs.setStringList(_key, valid);
    }
    return valid;
  }

  static Future<void> addFile(String path) async {
    final prefs = await SharedPreferences.getInstance();
    final list = prefs.getStringList(_key) ?? [];
    if (!list.contains(path)) {
      list.add(path);
      await prefs.setStringList(_key, list);
    }
  }

  static Future<void> removeFile(String path) async {
    final f = File(path);
    if (f.existsSync()) f.deleteSync();
    final prefs = await SharedPreferences.getInstance();
    final list = prefs.getStringList(_key) ?? [];
    list.remove(path);
    await prefs.setStringList(_key, list);
  }

  static Future<String> getDownloadDir() async {
    final dir = await getApplicationDocumentsDirectory();
    final dlDir = Directory('${dir.path}/downloads');
    if (!dlDir.existsSync()) {
      dlDir.createSync(recursive: true);
    }
    return dlDir.path;
  }
}

class HomeScreen extends StatefulWidget {
  const HomeScreen({super.key});

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> {
  int _tabIndex = 0;
  List<Map<String, dynamic>> _courses = [];
  bool _loading = true;
  String? _error;

  @override
  void initState() {
    super.initState();
    _fetchCourses();
  }

  Future<void> _fetchCourses() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final res = await http
          .get(Uri.parse(repoApiUrl))
          .timeout(const Duration(seconds: 25));
      if (res.statusCode != 200) {
        throw Exception('GitHub API Error: ${res.statusCode}');
      }
      final List data = jsonDecode(res.body);
      final txtFiles = data
          .where((e) => e['name'].toString().toLowerCase().endsWith('.txt'))
          .cast<Map<String, dynamic>>()
          .toList();
      setState(() {
        _courses = txtFiles;
        _loading = false;
      });
    } catch (e) {
      setState(() {
        _error = e.toString();
        _loading = false;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: Text(_tabIndex == 0 ? 'Courses (GitHub)' : 'Offline Downloads'),
        actions: [
          if (_tabIndex == 0)
            IconButton(
              icon: const Icon(Icons.refresh),
              tooltip: 'Refresh courses',
              onPressed: _fetchCourses,
            ),
        ],
      ),
      body: _tabIndex == 0 ? _buildCoursesTab() : const DownloadsTab(),
      bottomNavigationBar: NavigationBar(
        selectedIndex: _tabIndex,
        onDestinationSelected: (i) => setState(() => _tabIndex = i),
        destinations: const [
          NavigationDestination(
            icon: Icon(Icons.school_outlined),
            selectedIcon: Icon(Icons.school),
            label: 'Courses',
          ),
          NavigationDestination(
            icon: Icon(Icons.download_for_offline_outlined),
            selectedIcon: Icon(Icons.download_for_offline),
            label: 'Downloads',
          ),
        ],
      ),
    );
  }

  Widget _buildCoursesTab() {
    if (_loading) {
      return const Center(child: CircularProgressIndicator());
    }
    if (_error != null) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.all(20),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              const Icon(Icons.error_outline, color: Colors.redAccent, size: 42),
              const SizedBox(height: 12),
              Text('Error: $_error', textAlign: TextAlign.center),
              const SizedBox(height: 12),
              ElevatedButton.icon(
                onPressed: _fetchCourses,
                icon: const Icon(Icons.refresh),
                label: const Text('Retry'),
              ),
            ],
          ),
        ),
      );
    }
    if (_courses.isEmpty) {
      return const Center(
        child: Text('Repository me koi .txt file nahi mili.'),
      );
    }

    return RefreshIndicator(
      onRefresh: _fetchCourses,
      child: ListView.builder(
        padding: const EdgeInsets.all(12),
        itemCount: _courses.length,
        itemBuilder: (context, i) {
          final file = _courses[i];
          final name = file['name'].toString().replaceAll('.txt', '');
          final downloadUrl = file['download_url'].toString();
          return Card(
            child: ListTile(
              contentPadding:
                  const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
              leading: CircleAvatar(
                backgroundColor: Colors.tealAccent.withOpacity(0.15),
                child: const Icon(Icons.folder, color: Colors.tealAccent),
              ),
              title: Text(
                name,
                style: const TextStyle(fontWeight: FontWeight.w600),
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
              ),
              subtitle: const Text('Tap to view subjects, units & lectures'),
              trailing: const Icon(Icons.arrow_forward_ios, size: 16),
              onTap: () => Navigator.push(
                context,
                MaterialPageRoute(
                  builder: (_) => CourseDetailScreen(
                    courseName: name,
                    rawUrl: downloadUrl,
                  ),
                ),
              ),
            ),
          );
        },
      ),
    );
  }
}

class CourseDetailScreen extends StatefulWidget {
  final String courseName;
  final String rawUrl;

  const CourseDetailScreen({
    super.key,
    required this.courseName,
    required this.rawUrl,
  });

  @override
  State<CourseDetailScreen> createState() => _CourseDetailScreenState();
}

class _CourseDetailScreenState extends State<CourseDetailScreen> {
  Map<String, Map<String, List<MediaItem>>> _tree = {};
  final TokenPool _tokenPool = TokenPool();
  bool _loading = true;
  String? _error;
  String _search = '';
  final Map<String, double> _progress = {};
  final Map<String, String> _statusText = {};
  final Set<String> _downloadedNames = {};

  @override
  void initState() {
    super.initState();
    _loadExistingDownloads();
    _loadAndParse();
  }

  Future<void> _loadExistingDownloads() async {
    final files = await OfflineStore.getFiles();
    setState(() {
      _downloadedNames.clear();
      for (final f in files) {
        _downloadedNames.add(f.split('/').last);
      }
    });
  }

  Future<void> _loadAndParse() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final res = await http
          .get(Uri.parse(widget.rawUrl))
          .timeout(const Duration(seconds: 30));
      if (res.statusCode != 200) {
        throw Exception('TXT fetch failed (${res.statusCode})');
      }
      final lines = const LineSplitter().convert(utf8.decode(res.bodyBytes));
      final Map<String, Map<String, List<MediaItem>>> tree = {};
      final Set<String> seen = {};

      final unitReg = RegExp(r'(?:Unit|U)\s*0*(\d+)', caseSensitive: false);
      final lecReg =
          RegExp(r'(?:Lecture|Lec|L)\s*0*(\d+)', caseSensitive: false);

      for (final line in lines) {
        if (!line.contains('http')) continue;
        final idx = line.indexOf('http');
        final title = line
            .substring(0, idx)
            .replaceAll(RegExp(r'[\s:\-\[\]]+$'), '')
            .trim();
        final url = line.substring(idx).trim();
        if (seen.contains(url)) continue;

        final pathOnly = url.split('?')[0].toLowerCase();
        final isPdf = pathOnly.endsWith('.pdf');
        final isVideo = pathOnly.endsWith('.m3u8');
        if (!isPdf && !isVideo) continue;
        seen.add(url);

        if (isVideo) {
          _tokenPool.addFromUrl(url);
        }

        String subject = title.split(RegExp(r'\|\||II')).first.trim();
        if (subject.isEmpty) subject = 'General';

        final unitMatch = unitReg.firstMatch(title);
        final unit = unitMatch != null
            ? 'Unit ${unitMatch.group(1)!.padLeft(2, '0')}'
            : 'Unit 01';

        final lecMatch = lecReg.firstMatch(title);
        final lecNo =
            lecMatch != null ? int.tryParse(lecMatch.group(1)!) ?? 999 : 999;

        tree.putIfAbsent(subject, () => {});
        tree[subject]!.putIfAbsent(unit, () => []);
        tree[subject]![unit]!.add(MediaItem(
          course: widget.courseName,
          subject: subject,
          unit: unit,
          lectureNo: lecNo,
          title: title,
          url: url,
          isPdf: isPdf,
        ));
      }

      for (final sub in tree.values) {
        for (final list in sub.values) {
          list.sort((a, b) {
            final cmp = a.lectureNo.compareTo(b.lectureNo);
            if (cmp != 0) return cmp;
            return a.isPdf ? 1 : -1;
          });
        }
      }

      setState(() {
        _tree = tree;
        _loading = false;
      });
    } catch (e) {
      setState(() {
        _error = e.toString();
        _loading = false;
      });
    }
  }

  Future<void> _downloadItem(MediaItem item) async {
    if (_progress.containsKey(item.url)) return;
    final dlDir = await OfflineStore.getDownloadDir();
    final outPath = '$dlDir/${item.safeFileName}';

    setState(() {
      _progress[item.url] = 0.01;
      _statusText[item.url] = 'Starting...';
    });

    final dio = Dio(BaseOptions(
      headers: kStreamHeaders,
      connectTimeout: const Duration(seconds: 30),
      receiveTimeout: const Duration(seconds: 90),
      validateStatus: (s) => s != null && s < 500,
    ));

    try {
      if (item.isPdf) {
        final tmpPath = '$outPath.part';
        final resp = await dio.download(
          item.url,
          tmpPath,
          onReceiveProgress: (r, t) {
            if (t > 0 && mounted) {
              setState(() {
                _progress[item.url] = r / t;
                _statusText[item.url] = '${(r / t * 100).toStringAsFixed(0)}%';
              });
            }
          },
        );
        if ((resp.statusCode ?? 0) >= 400) {
          throw Exception('PDF HTTP ${resp.statusCode}');
        }
        final tmpFile = File(tmpPath);
        if (tmpFile.existsSync()) {
          await tmpFile.rename(outPath);
        }
      } else {
        final noQuery = item.url.split('?')[0];
        final baseUrl = baseDirOf(item.url);
        final tok = _tokenPool.tokenFor(item.url);

        var playlistRes = await dio.get<String>(
          item.url,
          options: Options(responseType: ResponseType.plain),
        );
        if (playlistRes.statusCode != 200 && tok != null) {
          playlistRes = await dio.get<String>(
            '$noQuery?edge-cache-token=$tok',
            options: Options(responseType: ResponseType.plain),
          );
        }
        if (playlistRes.statusCode != 200 || playlistRes.data == null) {
          throw Exception('Playlist HTTP ${playlistRes.statusCode}');
        }

        final lines = playlistRes.data!.split('\n');
        final segs = lines
            .map((l) => l.trim())
            .where((l) => l.isNotEmpty && !l.startsWith('#'))
            .map((l) {
              final segName = l.split('?')[0].split('/').last;
              return tok != null
                  ? '$baseUrl/$segName?edge-cache-token=$tok'
                  : '$baseUrl/$segName';
            }).toList();

        if (segs.isEmpty) {
          throw Exception('Playlist khaali hai');
        }

        final tempBase = await getTemporaryDirectory();
        final workDir = Directory(
            '${tempBase.path}/seg_${DateTime.now().millisecondsSinceEpoch}');
        workDir.createSync(recursive: true);

        const int batchSize = 6;
        final List<File> segFiles = List.generate(
          segs.length,
          (i) => File('${workDir.path}/${i.toString().padLeft(5, '0')}.ts'),
        );
        int completed = 0;

        for (int start = 0; start < segs.length; start += batchSize) {
          final end = (start + batchSize < segs.length)
              ? start + batchSize
              : segs.length;
          final futures = <Future<void>>[];

          for (int i = start; i < end; i++) {
            futures.add(() async {
              final f = segFiles[i];
              for (int attempt = 0; attempt < 4; attempt++) {
                try {
                  final resp = await dio.get<List<int>>(
                    segs[i],
                    options: Options(responseType: ResponseType.bytes),
                  );
                  if (resp.statusCode == 200 &&
                      resp.data != null &&
                      resp.data!.isNotEmpty) {
                    await f.writeAsBytes(resp.data!);
                    completed++;
                    if (mounted) {
                      setState(() {
                        _progress[item.url] = completed / segs.length;
                        _statusText[item.url] = '$completed/${segs.length}';
                      });
                    }
                    return;
                  }
                } catch (_) {
                  await Future.delayed(Duration(seconds: 1 + attempt * 2));
                }
              }
              throw Exception('Segment $i fail ho gaya');
            }());
          }
          await Future.wait(futures);
        }

        if (mounted) {
          setState(() => _statusText[item.url] = 'Merging...');
        }

        final joinedFile = File('${workDir.path}/all.ts');
        final sink = joinedFile.openWrite();
        for (final f in segFiles) {
          sink.add(await f.readAsBytes());
        }
        await sink.close();

        final tmpMp4 = '$outPath.part.mp4';
        final session = await FFmpegKit.execute(
          '-y -loglevel error -i "${joinedFile.path}" -c copy -bsf:a aac_adtstoasc -movflags +faststart "$tmpMp4"',
        );
        final rc = await session.getReturnCode();
        if (!ReturnCode.isSuccess(rc)) {
          throw Exception('FFmpeg merge fail hua');
        }
        await File(tmpMp4).rename(outPath);
        if (workDir.existsSync()) workDir.deleteSync(recursive: true);
      }

      await OfflineStore.addFile(outPath);
      if (mounted) {
        setState(() {
          _progress.remove(item.url);
          _statusText.remove(item.url);
          _downloadedNames.add(item.safeFileName);
        });
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Saved offline: ${item.title}')),
        );
      }
    } catch (e) {
      if (mounted) {
        setState(() {
          _progress.remove(item.url);
          _statusText.remove(item.url);
        });
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Download error: $e')),
        );
      }
    } finally {
      dio.close(force: true);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title:
            Text(widget.courseName, maxLines: 1, overflow: TextOverflow.ellipsis),
        actions: [
          IconButton(
            icon: const Icon(Icons.refresh),
            onPressed: _loadAndParse,
          ),
        ],
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : _error != null
              ? Center(child: Text('Error: $_error'))
              : Column(
                  children: [
                    Padding(
                      padding: const EdgeInsets.all(10),
                      child: TextField(
                        decoration: InputDecoration(
                          hintText: 'Lecture ya PDF search karein...',
                          prefixIcon: const Icon(Icons.search),
                          isDense: true,
                          border: OutlineInputBorder(
                            borderRadius: BorderRadius.circular(12),
                          ),
                        ),
                        onChanged: (v) =>
                            setState(() => _search = v.toLowerCase().trim()),
                      ),
                    ),
                    Expanded(
                      child: ListView(
                        children: _tree.entries.map((subEntry) {
                          final filteredUnits = <String, List<MediaItem>>{};
                          subEntry.value.forEach((u, list) {
                            final fl = list
                                .where((it) =>
                                    _search.isEmpty ||
                                    it.title.toLowerCase().contains(_search))
                                .toList();
                            if (fl.isNotEmpty) filteredUnits[u] = fl;
                          });
                          if (filteredUnits.isEmpty) {
                            return const SizedBox.shrink();
                          }

                          return ExpansionTile(
                            initiallyExpanded: true,
                            leading: const Icon(Icons.menu_book,
                                color: Colors.tealAccent),
                            title: Text(
                              subEntry.key,
                              style:
                                  const TextStyle(fontWeight: FontWeight.bold),
                            ),
                            children: filteredUnits.entries.map((unitEntry) {
                              return ExpansionTile(
                                leading: const Icon(Icons.folder_open),
                                title: Text(
                                    '${unitEntry.key} (${unitEntry.value.length})'),
                                children: unitEntry.value.map((item) {
                                  final prog = _progress[item.url];
                                  final isSaved = _downloadedNames
                                      .contains(item.safeFileName);
                                  return ListTile(
                                    leading: Icon(
                                      item.isPdf
                                          ? Icons.picture_as_pdf
                                          : Icons.play_circle_fill,
                                      color: item.isPdf
                                          ? Colors.redAccent
                                          : Colors.tealAccent,
                                    ),
                                    title: Text(
                                      item.title,
                                      style: const TextStyle(fontSize: 13),
                                    ),
                                    subtitle: prog != null
                                        ? Text(
                                            _statusText[item.url] ?? '',
                                            style: const TextStyle(
                                                fontSize: 11,
                                                color: Colors.tealAccent),
                                          )
                                        : isSaved
                                            ? const Text(
                                                'Downloaded',
                                                style: TextStyle(
                                                    fontSize: 11,
                                                    color: Colors.greenAccent),
                                              )
                                            : null,
                                    trailing: prog != null
                                        ? SizedBox(
                                            width: 24,
                                            height: 24,
                                            child: CircularProgressIndicator(
                                              value: prog > 0 ? prog : null,
                                              strokeWidth: 2.5,
                                            ),
                                          )
                                        : IconButton(
                                            icon: Icon(
                                              isSaved
                                                  ? Icons.check_circle
                                                  : Icons.download,
                                              color: isSaved
                                                  ? Colors.greenAccent
                                                  : null,
                                            ),
                                            onPressed: () =>
                                                _downloadItem(item),
                                          ),
                                    onTap: () {
                                      if (item.isPdf) {
                                        Navigator.push(
                                          context,
                                          MaterialPageRoute(
                                            builder: (_) => PdfViewerScreen(
                                              title: item.title,
                                              url: item.url,
                                            ),
                                          ),
                                        );
                                      } else {
                                        Navigator.push(
                                          context,
                                          MaterialPageRoute(
                                            builder: (_) => VideoPlayerScreen(
                                              title: item.title,
                                              url: item.url,
                                              tokenPool: _tokenPool,
                                            ),
                                          ),
                                        );
                                      }
                                    },
                                  );
                                }).toList(),
                              );
                            }).toList(),
                          );
                        }).toList(),
                      ),
                    ),
                  ],
                ),
    );
  }
}

class VideoPlayerScreen extends StatefulWidget {
  final String title;
  final String url;
  final bool isLocal;
  final TokenPool? tokenPool;

  const VideoPlayerScreen({
    super.key,
    required this.title,
    required this.url,
    this.isLocal = false,
    this.tokenPool,
  });

  @override
  State<VideoPlayerScreen> createState() => _VideoPlayerScreenState();
}

class _VideoPlayerScreenState extends State<VideoPlayerScreen> {
  late final Player player = Player();
  late final VideoController controller = VideoController(player);
  LocalHlsProxy? _proxy;
  double _speed = 1.0;
  bool _preparing = true;

  @override
  void initState() {
    super.initState();
    _initPlayback();
  }

  Future<void> _initPlayback() async {
    if (widget.isLocal) {
      await player.open(Media(widget.url));
    } else {
      _proxy = LocalHlsProxy();
      final localUrl = await _proxy!.start(
        widget.url,
        widget.tokenPool ?? TokenPool(),
      );
      await player.open(Media(localUrl));
    }
    if (mounted) {
      setState(() => _preparing = false);
    }
  }

  @override
  void dispose() {
    _proxy?.stop();
    player.dispose();
    super.dispose();
  }

  void _cycleSpeed() {
    const speeds = [1.0, 1.25, 1.5, 1.75, 2.0];
    final nextIdx = (speeds.indexOf(_speed) + 1) % speeds.length;
    setState(() => _speed = speeds[nextIdx]);
    player.setRate(_speed);
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: Text(widget.title, maxLines: 1, overflow: TextOverflow.ellipsis),
        actions: [
          TextButton(
            onPressed: _cycleSpeed,
            child: Text(
              '${_speed}x',
              style: const TextStyle(
                  color: Colors.tealAccent, fontWeight: FontWeight.bold),
            ),
          ),
        ],
      ),
      body: Center(
        child: _preparing
            ? const CircularProgressIndicator()
            : Video(controller: controller),
      ),
    );
  }
}

class PdfViewerScreen extends StatelessWidget {
  final String title;
  final String url;
  final bool isLocal;

  const PdfViewerScreen({
    super.key,
    required this.title,
    required this.url,
    this.isLocal = false,
  });

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: Text(title, maxLines: 1, overflow: TextOverflow.ellipsis),
      ),
      body: isLocal
          ? SfPdfViewer.file(File(url))
          : SfPdfViewer.network(url, headers: kStreamHeaders),
    );
  }
}

class DownloadsTab extends StatefulWidget {
  const DownloadsTab({super.key});

  @override
  State<DownloadsTab> createState() => _DownloadsTabState();
}

class _DownloadsTabState extends State<DownloadsTab> {
  List<String> _files = [];

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    final files = await OfflineStore.getFiles();
    setState(() => _files = files);
  }

  @override
  Widget build(BuildContext context) {
    if (_files.isEmpty) {
      return const Center(
        child: Text('Abhi koi offline video ya PDF downloaded nahi hai.'),
      );
    }
    return RefreshIndicator(
      onRefresh: _load,
      child: ListView.builder(
        padding: const EdgeInsets.all(8),
        itemCount: _files.length,
        itemBuilder: (context, i) {
          final path = _files[i];
          final name = path.split('/').last;
          final isPdf = name.toLowerCase().endsWith('.pdf');
          final sizeMb =
              (File(path).lengthSync() / (1024 * 1024)).toStringAsFixed(1);
          return Card(
            child: ListTile(
              leading: Icon(
                isPdf ? Icons.picture_as_pdf : Icons.video_file,
                color: isPdf ? Colors.redAccent : Colors.tealAccent,
              ),
              title: Text(name, maxLines: 2, overflow: TextOverflow.ellipsis),
              subtitle: Text('$sizeMb MB • Offline Ready'),
              trailing: IconButton(
                icon: const Icon(Icons.delete_outline, color: Colors.redAccent),
                onPressed: () async {
                  await OfflineStore.removeFile(path);
                  await _load();
                },
              ),
              onTap: () {
                Navigator.push(
                  context,
                  MaterialPageRoute(
                    builder: (_) => isPdf
                        ? PdfViewerScreen(title: name, url: path, isLocal: true)
                        : VideoPlayerScreen(
                            title: name, url: path, isLocal: true),
                  ),
                );
              },
            ),
          );
        },
      ),
    );
  }
}
