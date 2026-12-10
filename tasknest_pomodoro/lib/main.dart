import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

void main() => runApp(const PomodoroApp());

enum PomodoroPhase {
  focus('Focus Session', 25 * 60),
  shortBreak('Short Break', 5 * 60),
  longBreak('Long Break', 15 * 60);

  const PomodoroPhase(this.label, this.defaultSeconds);
  final String label;
  final int defaultSeconds;
}

class PomodoroSessionContext {
  const PomodoroSessionContext({
    this.taskId,
    this.taskTitle = 'General Study Session',
    this.subject = 'Focus Mode',
    this.isCompleted = false,
    this.themeMode = 'System',
  });

  factory PomodoroSessionContext.fromMap(Map<dynamic, dynamic>? data) {
    if (data == null) return const PomodoroSessionContext();
    final rawId = data['taskId'];
    final taskId = rawId is int ? rawId : (rawId is num ? rawId.toInt() : null);
    final title = (data['taskTitle'] as String?)?.trim();
    final subject = (data['subject'] as String?)?.trim();
    return PomodoroSessionContext(
      taskId: taskId != null && taskId > 0 ? taskId : null,
      taskTitle: (title != null && title.isNotEmpty)
          ? title
          : 'General Study Session',
      subject: (subject != null && subject.isNotEmpty)
          ? subject
          : 'Focus Mode',
      isCompleted: data['isCompleted'] == true,
      themeMode: (data['themeMode'] as String?) ?? 'System',
    );
  }

  final int? taskId;
  final String taskTitle;
  final String subject;
  final bool isCompleted;
  final String themeMode;

  PomodoroSessionContext copyWith({bool? isCompleted}) {
    return PomodoroSessionContext(
      taskId: taskId,
      taskTitle: taskTitle,
      subject: subject,
      isCompleted: isCompleted ?? this.isCompleted,
      themeMode: themeMode,
    );
  }
}

class PomodoroApp extends StatefulWidget {
  const PomodoroApp({super.key});

  @override
  State<PomodoroApp> createState() => _PomodoroAppState();
}

class _PomodoroAppState extends State<PomodoroApp> {
  static const _channel = MethodChannel('com.example.tasknest/pomodoro');
  PomodoroSessionContext _session = const PomodoroSessionContext();

  @override
  void initState() {
    super.initState();
    _channel.setMethodCallHandler(_handleNativeCall);
    _fetchInitialSession();
  }

  Future<dynamic> _handleNativeCall(MethodCall call) async {
    if (call.method == 'setSession' && call.arguments is Map) {
      setState(() {
        _session = PomodoroSessionContext.fromMap(
          call.arguments as Map<dynamic, dynamic>,
        );
      });
    }
    return null;
  }

  Future<void> _fetchInitialSession() async {
    try {
      final result = await _channel.invokeMethod<Map<dynamic, dynamic>>(
        'getSessionInfo',
      );
      if (!mounted || result == null) return;
      setState(() {
        _session = PomodoroSessionContext.fromMap(result);
      });
    } on MissingPluginException {
      // Standalone flutter run / widget tests fall back to default context.
    }
  }

  Future<void> _markTaskCompleted(int taskId) async {
    try {
      await _channel.invokeMethod<void>('completeTask', {'taskId': taskId});
    } on MissingPluginException {
      // Ignore when running standalone without native host.
    }
    if (!mounted) return;
    setState(() {
      _session = _session.copyWith(isCompleted: true);
    });
  }

  Future<void> _closeTimer() async {
    try {
      await _channel.invokeMethod<void>('closeTimer');
    } on MissingPluginException {
      // Ignore when running standalone.
    }
  }

  ThemeMode _resolveThemeMode() {
    switch (_session.themeMode) {
      case 'Dark':
        return ThemeMode.dark;
      case 'Light':
        return ThemeMode.light;
      default:
        return ThemeMode.system;
    }
  }

  @override
  Widget build(BuildContext context) {
    const seedColor = Color(0xFF4F46E5);
    return MaterialApp(
      debugShowCheckedModeBanner: false,
      title: 'TaskNest Focus Timer',
      themeMode: _resolveThemeMode(),
      theme: ThemeData(
        useMaterial3: true,
        colorSchemeSeed: seedColor,
        brightness: Brightness.light,
      ),
      darkTheme: ThemeData(
        useMaterial3: true,
        colorSchemeSeed: seedColor,
        brightness: Brightness.dark,
      ),
      home: PomodoroScreen(
        session: _session,
        onMarkTaskDone: _markTaskCompleted,
        onClose: _closeTimer,
      ),
    );
  }
}

class PomodoroScreen extends StatefulWidget {
  const PomodoroScreen({
    super.key,
    required this.session,
    required this.onMarkTaskDone,
    required this.onClose,
  });

  final PomodoroSessionContext session;
  final Future<void> Function(int taskId) onMarkTaskDone;
  final Future<void> Function() onClose;

  @override
  State<PomodoroScreen> createState() => _PomodoroScreenState();
}

class _PomodoroScreenState extends State<PomodoroScreen> {
  PomodoroPhase _phase = PomodoroPhase.focus;
  late int _remainingSeconds = _phase.defaultSeconds;
  int _completedFocusSessions = 0;
  bool _isRunning = false;
  Timer? _timer;

  @override
  void didUpdateWidget(covariant PomodoroScreen oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.session.taskId != widget.session.taskId) {
      _selectPhase(PomodoroPhase.focus);
    }
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  void _toggleTimer() {
    if (_isRunning) {
      _pauseTimer();
    } else {
      _startTimer();
    }
  }

  void _startTimer() {
    _timer?.cancel();
    setState(() => _isRunning = true);
    _timer = Timer.periodic(const Duration(seconds: 1), (_) {
      if (!mounted) return;
      if (_remainingSeconds <= 1) {
        _onPhaseCompleted();
      } else {
        setState(() => _remainingSeconds--);
      }
    });
  }

  void _pauseTimer() {
    _timer?.cancel();
    setState(() => _isRunning = false);
  }

  void _resetTimer() {
    _timer?.cancel();
    setState(() {
      _isRunning = false;
      _remainingSeconds = _phase.defaultSeconds;
    });
  }

  void _selectPhase(PomodoroPhase phase) {
    _timer?.cancel();
    setState(() {
      _phase = phase;
      _isRunning = false;
      _remainingSeconds = phase.defaultSeconds;
    });
  }

  void _onPhaseCompleted() {
    _timer?.cancel();
    final finishedPhase = _phase;
    var nextSessions = _completedFocusSessions;
    PomodoroPhase nextPhase;

    if (finishedPhase == PomodoroPhase.focus) {
      nextSessions++;
      nextPhase = nextSessions % 4 == 0
          ? PomodoroPhase.longBreak
          : PomodoroPhase.shortBreak;
    } else {
      nextPhase = PomodoroPhase.focus;
    }

    setState(() {
      _isRunning = false;
      _completedFocusSessions = nextSessions;
      _phase = nextPhase;
      _remainingSeconds = nextPhase.defaultSeconds;
    });

    if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            '${finishedPhase.label} complete! Ready for ${nextPhase.label}.',
          ),
        ),
      );
    }
  }

  String _formatTime(int totalSeconds) {
    final minutes = (totalSeconds ~/ 60).toString().padLeft(2, '0');
    final seconds = (totalSeconds % 60).toString().padLeft(2, '0');
    return '$minutes:$seconds';
  }

  @override
  Widget build(BuildContext context) {
    final colorScheme = Theme.of(context).colorScheme;
    final total = _phase.defaultSeconds;
    final progress = total > 0 ? (_remainingSeconds / total).clamp(0.0, 1.0) : 0.0;
    final accentColor = _phase == PomodoroPhase.focus
        ? colorScheme.primary
        : colorScheme.tertiary;

    return Scaffold(
      appBar: AppBar(
        leading: IconButton(
          icon: const Icon(Icons.arrow_back),
          tooltip: 'Back to TaskNest',
          onPressed: widget.onClose,
        ),
        title: const Text('Focus Timer'),
        centerTitle: true,
      ),
      body: SafeArea(
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 12),
          child: Column(
            children: [
              _TaskContextCard(
                session: widget.session,
                onMarkTaskDone: widget.onMarkTaskDone,
              ),
              const SizedBox(height: 16),
              SegmentedButton<PomodoroPhase>(
                segments: const [
                  ButtonSegment(
                    value: PomodoroPhase.focus,
                    label: Text('Focus'),
                  ),
                  ButtonSegment(
                    value: PomodoroPhase.shortBreak,
                    label: Text('Break'),
                  ),
                  ButtonSegment(
                    value: PomodoroPhase.longBreak,
                    label: Text('Long'),
                  ),
                ],
                selected: {_phase},
                onSelectionChanged: (selection) => _selectPhase(selection.first),
              ),
              Expanded(
                child: Center(
                  child: SizedBox(
                    width: 248,
                    height: 248,
                    child: CustomPaint(
                      painter: _TimerRingPainter(
                        progress: progress,
                        trackColor: colorScheme.surfaceContainerHighest,
                        progressColor: accentColor,
                      ),
                      child: Column(
                        mainAxisAlignment: MainAxisAlignment.center,
                        children: [
                          Text(
                            _phase.label,
                            style: Theme.of(context).textTheme.labelLarge
                                ?.copyWith(color: colorScheme.onSurfaceVariant),
                          ),
                          const SizedBox(height: 6),
                          Text(
                            _formatTime(_remainingSeconds),
                            style: Theme.of(context).textTheme.displayMedium
                                ?.copyWith(
                                  fontWeight: FontWeight.bold,
                                  fontFeatures: const [
                                    FontFeature.tabularFigures(),
                                  ],
                                ),
                          ),
                          const SizedBox(height: 6),
                          Text(
                            '$_completedFocusSessions focus session${_completedFocusSessions == 1 ? '' : 's'} done',
                            style: Theme.of(context).textTheme.bodySmall
                                ?.copyWith(color: colorScheme.onSurfaceVariant),
                          ),
                        ],
                      ),
                    ),
                  ),
                ),
              ),
              Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  OutlinedButton.icon(
                    onPressed: _resetTimer,
                    icon: const Icon(Icons.refresh),
                    label: const Text('Reset'),
                  ),
                  const SizedBox(width: 12),
                  FilledButton.icon(
                    onPressed: _toggleTimer,
                    style: FilledButton.styleFrom(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 28,
                        vertical: 14,
                      ),
                    ),
                    icon: Icon(_isRunning ? Icons.pause : Icons.play_arrow),
                    label: Text(_isRunning ? 'Pause' : 'Start'),
                  ),
                  const SizedBox(width: 12),
                  IconButton.outlined(
                    tooltip: 'Next phase',
                    onPressed: _onPhaseCompleted,
                    icon: const Icon(Icons.skip_next),
                  ),
                ],
              ),
              const SizedBox(height: 16),
            ],
          ),
        ),
      ),
    );
  }
}

class _TaskContextCard extends StatelessWidget {
  const _TaskContextCard({
    required this.session,
    required this.onMarkTaskDone,
  });

  final PomodoroSessionContext session;
  final Future<void> Function(int taskId) onMarkTaskDone;

  @override
  Widget build(BuildContext context) {
    final colorScheme = Theme.of(context).colorScheme;
    final taskId = session.taskId;

    return Card(
      elevation: 0,
      color: colorScheme.surfaceContainerLow,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(16)),
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Row(
          children: [
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    session.subject.toUpperCase(),
                    style: Theme.of(context).textTheme.labelSmall?.copyWith(
                      color: colorScheme.primary,
                      fontWeight: FontWeight.w700,
                      letterSpacing: 0.6,
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    session.taskTitle,
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                    style: Theme.of(context).textTheme.titleMedium?.copyWith(
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                ],
              ),
            ),
            if (taskId != null) ...[
              const SizedBox(width: 12),
              session.isCompleted
                  ? Chip(
                      avatar: Icon(
                        Icons.check_circle,
                        size: 18,
                        color: colorScheme.primary,
                      ),
                      label: const Text('Done'),
                    )
                  : FilledButton.tonalIcon(
                      onPressed: () => onMarkTaskDone(taskId),
                      icon: const Icon(Icons.check, size: 18),
                      label: const Text('Done'),
                    ),
            ],
          ],
        ),
      ),
    );
  }
}

class _TimerRingPainter extends CustomPainter {
  const _TimerRingPainter({
    required this.progress,
    required this.trackColor,
    required this.progressColor,
  });

  final double progress;
  final Color trackColor;
  final Color progressColor;

  @override
  void paint(Canvas canvas, Size size) {
    const strokeWidth = 14.0;
    final center = Offset(size.width / 2, size.height / 2);
    final radius = (math.min(size.width, size.height) - strokeWidth) / 2;

    final trackPaint = Paint()
      ..color = trackColor
      ..style = PaintingStyle.stroke
      ..strokeWidth = strokeWidth;

    final progressPaint = Paint()
      ..color = progressColor
      ..style = PaintingStyle.stroke
      ..strokeWidth = strokeWidth
      ..strokeCap = StrokeCap.round;

    canvas.drawCircle(center, radius, trackPaint);
    canvas.drawArc(
      Rect.fromCircle(center: center, radius: radius),
      -math.pi / 2,
      2 * math.pi * progress,
      false,
      progressPaint,
    );
  }

  @override
  bool shouldRepaint(covariant _TimerRingPainter oldDelegate) {
    return oldDelegate.progress != progress ||
        oldDelegate.trackColor != trackColor ||
        oldDelegate.progressColor != progressColor;
  }
}
