import AsyncStorage from '@react-native-async-storage/async-storage';
import { useEffect, useRef, useState } from 'react';
import { ActivityIndicator, FlatList, KeyboardAvoidingView, Platform, Pressable, Text, TextInput, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { chatApi, type ChatTurn } from '@/api';
import { RichText } from '@/components/rich-text';
import { styles, TAB_SCREEN_EDGES } from '@/components/ui';
import { colors, radius, spacing } from '@/constants/theme';

type Msg = { id: string; text: string; sender: 'user' | 'bot'; error?: boolean; welcome?: boolean };

const KEY = 'ai_chat_v1';
const MAX_LENGTH = 500;
const WELCOME: Msg = {
  id: 'welcome',
  sender: 'bot',
  welcome: true,
  text: 'Xin chào! Mình là trợ lý AI của **Sweet Bakery** 🍰\nBạn cần tìm bánh sinh nhật, bánh mì hay cần tư vấn gì không ạ?',
};
const SUGGESTIONS = ['Gợi ý bánh sinh nhật dưới 400k', 'Bánh mì nào rẻ nhất?', 'Bánh nào hợp ăn sáng?'];

export default function ChatScreen() {
  const [messages, setMessages] = useState<Msg[]>([WELCOME]);
  const [input, setInput] = useState('');
  const [loading, setLoading] = useState(false);
  const listRef = useRef<FlatList<Msg>>(null);

  useEffect(() => {
    AsyncStorage.getItem(KEY)
      .then((raw) => {
        const saved = raw ? JSON.parse(raw) : null;
        if (Array.isArray(saved) && saved.length) setMessages(saved);
      })
      .catch(() => {});
  }, []);

  useEffect(() => {
    AsyncStorage.setItem(KEY, JSON.stringify(messages.slice(-40))).catch(() => {});
    setTimeout(() => listRef.current?.scrollToEnd({ animated: true }), 50);
  }, [messages]);

  const ask = async (text: string, previous: Msg[]) => {
    setLoading(true);
    const history: ChatTurn[] = previous
      .filter((m) => !m.welcome && !m.error)
      .slice(-10)
      .map((m) => ({ role: m.sender, text: m.text }));
    try {
      const res = await chatApi.send(text, history);
      setMessages((prev) => [...prev, { id: `${Date.now()}b`, sender: 'bot', text: res?.reply || 'Xin lỗi, mình chưa hiểu ý bạn.' }]);
    } catch (e) {
      setMessages((prev) => [...prev, { id: `${Date.now()}e`, sender: 'bot', error: true, text: (e as Error).message }]);
    } finally {
      setLoading(false);
    }
  };

  const send = (raw?: string) => {
    const text = (raw ?? input).trim().slice(0, MAX_LENGTH);
    if (!text || loading) return;
    const previous = messages;
    setMessages((prev) => [...prev, { id: `${Date.now()}u`, sender: 'user', text }]);
    setInput('');
    ask(text, previous);
  };

  const retry = () => {
    const idx = messages.map((m) => m.sender).lastIndexOf('user');
    if (idx < 0 || loading) return;
    const previous = messages.slice(0, idx);
    setMessages(messages.slice(0, idx + 1));
    ask(messages[idx].text, previous);
  };

  const last = messages[messages.length - 1];

  return (
    <SafeAreaView style={styles.screen} edges={TAB_SCREEN_EDGES}>
      <View style={[styles.row, { paddingHorizontal: spacing.lg, paddingTop: spacing.sm, paddingBottom: spacing.sm }]}>
        <View>
          <Text style={styles.title}>Tư vấn AI</Text>
          <Text style={styles.muted}>Trả lời dựa trên thực đơn hiện có</Text>
        </View>
        <Pressable onPress={() => !loading && setMessages([WELCOME])} hitSlop={8}>
          <Text style={{ color: colors.primary, fontWeight: '700' }}>Làm mới</Text>
        </Pressable>
      </View>

      <KeyboardAvoidingView style={{ flex: 1 }} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <FlatList
          ref={listRef}
          data={messages}
          keyExtractor={(m) => m.id}
          contentContainerStyle={{ padding: spacing.lg, gap: spacing.sm }}
          keyboardShouldPersistTaps="handled"
          renderItem={({ item }) => {
            const mine = item.sender === 'user';
            return (
              <View
                style={{
                  alignSelf: mine ? 'flex-end' : 'flex-start',
                  maxWidth: '86%',
                  backgroundColor: mine ? colors.primary : item.error ? colors.dangerSoft : colors.card,
                  borderRadius: radius.lg,
                  borderBottomRightRadius: mine ? 4 : radius.lg,
                  borderBottomLeftRadius: mine ? radius.lg : 4,
                  padding: spacing.md,
                  borderWidth: mine ? 0 : 1,
                  borderColor: item.error ? colors.danger : colors.border,
                  gap: spacing.sm,
                }}>
                {mine ? <Text style={{ color: '#fff', fontSize: 15, lineHeight: 21 }}>{item.text}</Text> : <RichText text={item.text} color={item.error ? colors.danger : colors.text} />}
                {item.error && item === last && (
                  <Pressable onPress={retry} style={{ alignSelf: 'flex-start', backgroundColor: colors.danger, borderRadius: radius.pill, paddingHorizontal: 12, paddingVertical: 6 }}>
                    <Text style={{ color: '#fff', fontWeight: '700' }}>Thử lại</Text>
                  </Pressable>
                )}
              </View>
            );
          }}
          ListFooterComponent={
            loading ? (
              <View style={{ alignSelf: 'flex-start', flexDirection: 'row', gap: 8, alignItems: 'center', padding: spacing.sm }}>
                <ActivityIndicator color={colors.primary} />
                <Text style={styles.muted}>Đang trả lời...</Text>
              </View>
            ) : messages.length === 1 ? (
              <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: spacing.sm, marginTop: spacing.sm }}>
                {SUGGESTIONS.map((s) => (
                  <Pressable key={s} onPress={() => send(s)} style={{ borderWidth: 1, borderColor: colors.primary, borderRadius: radius.pill, paddingHorizontal: 12, paddingVertical: 8 }}>
                    <Text style={{ color: colors.primaryDark }}>{s}</Text>
                  </Pressable>
                ))}
              </View>
            ) : undefined
          }
        />

        <View style={{ flexDirection: 'row', gap: spacing.sm, padding: spacing.md, borderTopWidth: 1, borderColor: colors.border, backgroundColor: colors.card, alignItems: 'flex-end' }}>
          <TextInput
            value={input}
            onChangeText={setInput}
            placeholder="Hỏi về bánh..."
            placeholderTextColor={colors.textMuted}
            maxLength={MAX_LENGTH}
            multiline
            editable={!loading}
            style={[styles.input, { flex: 1, maxHeight: 110, paddingTop: 12 }]}
          />
          <Pressable
            onPress={() => send()}
            disabled={loading || !input.trim()}
            style={{ backgroundColor: colors.primary, borderRadius: radius.pill, paddingHorizontal: 18, height: 48, justifyContent: 'center', opacity: loading || !input.trim() ? 0.5 : 1 }}>
            <Text style={{ color: '#fff', fontWeight: '700' }}>Gửi</Text>
          </Pressable>
        </View>
      </KeyboardAvoidingView>
    </SafeAreaView>
  );
}
