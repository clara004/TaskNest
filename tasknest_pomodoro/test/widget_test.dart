import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:tasknest_pomodoro/main.dart';

void main() {
  testWidgets('Pomodoro timer renders and switches phases', (tester) async {
    await tester.pumpWidget(const PomodoroApp());

    expect(find.text('Focus Timer'), findsOneWidget);
    expect(find.text('25:00'), findsOneWidget);
    expect(find.text('Start'), findsOneWidget);

    await tester.tap(find.text('Break'));
    await tester.pumpAndSettle();

    expect(find.text('05:00'), findsOneWidget);

    await tester.tap(find.text('Start'));
    await tester.pump(const Duration(seconds: 2));

    expect(find.text('04:58'), findsOneWidget);
    expect(find.text('Pause'), findsOneWidget);

    await tester.tap(find.text('Reset'));
    await tester.pumpAndSettle();

    expect(find.text('05:00'), findsOneWidget);
    expect(find.text('Start'), findsOneWidget);
  });
}
