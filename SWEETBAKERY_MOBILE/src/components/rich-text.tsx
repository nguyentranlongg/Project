import { router } from 'expo-router';
import { Text, View } from 'react-native';

import { colors } from '@/constants/theme';

/** Hiển thị câu trả lời của AI: **đậm**, gạch đầu dòng, [Tên bánh](ID) -> mở trang sản phẩm */
function Inline({ text, color }: { text: string; color: string }) {
  const regex = /\*\*(.+?)\*\*|\[([^\]]+)\]\(([A-Za-z0-9_-]+)\)/g;
  const parts: React.ReactNode[] = [];
  let last = 0;
  let m: RegExpExecArray | null;
  while ((m = regex.exec(text)) !== null) {
    if (m.index > last) parts.push(text.slice(last, m.index));
    if (m[1] !== undefined) {
      parts.push(
        <Text key={m.index} style={{ fontWeight: '700' }}>
          {m[1]}
        </Text>,
      );
    } else {
      const id = m[3];
      parts.push(
        <Text
          key={m.index}
          style={{ color: colors.primary, fontWeight: '700', textDecorationLine: 'underline' }}
          onPress={() => router.push({ pathname: '/product/[id]', params: { id } })}>
          {m[2]}
        </Text>,
      );
    }
    last = regex.lastIndex;
  }
  if (last < text.length) parts.push(text.slice(last));
  return <Text style={{ color, fontSize: 15, lineHeight: 21 }}>{parts}</Text>;
}

export function RichText({ text, color = colors.text }: { text: string; color?: string }) {
  const lines = String(text ?? '').split('\n');
  return (
    <View style={{ gap: 2 }}>
      {lines.map((raw, i) => {
        const line = raw.trimEnd();
        if (!line.trim()) return <View key={i} style={{ height: 6 }} />;
        const bullet = line.match(/^\s*[*\-•]\s+(.*)$/);
        if (bullet) {
          return (
            <View key={i} style={{ flexDirection: 'row', gap: 6, paddingLeft: 2 }}>
              <Text style={{ color, fontSize: 15, lineHeight: 21 }}>•</Text>
              <View style={{ flex: 1 }}>
                <Inline text={bullet[1]} color={color} />
              </View>
            </View>
          );
        }
        return <Inline key={i} text={line} color={color} />;
      })}
    </View>
  );
}
