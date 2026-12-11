import io

p = r'src\com\lyricbridge\app\MediaListener.java'
s = io.open(p, encoding='utf-8').read()

marker = 'if (sameTrack && Math.abs(posMs - expected) > 3000) {'
i = s.index(marker)
j = s.index('restartAsNewSong();', i)
k = s.index('\n            }\n', j) + len('\n            }\n')

new = '''            if (jumpPending) {
                // Подтверждение через тик: если трек успел смениться, это
                // была смена трека, а не перезапуск — трогать текст не нужно.
                jumpPending = false;
                if (sameTrack) {
                    restartAsNewSong();
                }
            } else if (sameTrack && Math.abs(posMs - expected) > 3000) {
                jumpPending = true;
                posMs = expected;
            }
'''
s = s[:i] + new + s[k:]

if 'private boolean jumpPending;' not in s:
    s = s.replace('    private int idleTicks;',
                  '    private int idleTicks;\n    private boolean jumpPending;', 1)

io.open(p, 'w', encoding='utf-8').write(s)
print('two-tick confirmation added cleanly')
