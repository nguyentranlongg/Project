import { router } from 'expo-router';
import type { ReactNode } from 'react';
import {
  ActivityIndicator,
  Platform,
  Pressable,
  StyleSheet,
  Text,
  TextInput,
  View,
  type StyleProp,
  type TextInputProps,
  type TextStyle,
  type ViewStyle,
} from 'react-native';

import { colors, radius, spacing } from '@/constants/theme';

export function Button({
  title,
  onPress,
  variant = 'primary',
  loading,
  disabled,
  style,
  small,
}: {
  title: string;
  onPress?: () => void;
  variant?: 'primary' | 'outline' | 'ghost' | 'danger' | 'success';
  loading?: boolean;
  disabled?: boolean;
  style?: StyleProp<ViewStyle>;
  small?: boolean;
}) {
  const v = variantStyles[variant];
  const isDisabled = disabled || loading;
  return (
    <Pressable
      onPress={onPress}
      disabled={isDisabled}
      accessibilityRole="button"
      style={({ pressed }) => [
        styles.btn,
        small && styles.btnSmall,
        v.box,
        pressed && { opacity: 0.85 },
        isDisabled && { opacity: 0.5 },
        style,
      ]}>
      {loading ? (
        <ActivityIndicator color={v.text.color} />
      ) : (
        <Text style={[styles.btnText, small && { fontSize: 13 }, v.text]}>{title}</Text>
      )}
    </Pressable>
  );
}

const variantStyles: Record<string, { box: ViewStyle; text: TextStyle }> = {
  primary: { box: { backgroundColor: colors.primary }, text: { color: '#fff' } },
  success: { box: { backgroundColor: colors.success }, text: { color: '#fff' } },
  danger: { box: { backgroundColor: colors.danger }, text: { color: '#fff' } },
  outline: { box: { borderWidth: 1.5, borderColor: colors.primary, backgroundColor: 'transparent' }, text: { color: colors.primary } },
  ghost: { box: { backgroundColor: colors.primarySoft }, text: { color: colors.primaryDark } },
};

export function Card({ children, style }: { children: ReactNode; style?: StyleProp<ViewStyle> }) {
  return <View style={[styles.card, style]}>{children}</View>;
}

export function Field({ label, error, ...props }: TextInputProps & { label: string; error?: string }) {
  return (
    <View style={{ gap: 6 }}>
      <Text style={styles.label}>{label}</Text>
      <TextInput placeholderTextColor={colors.textMuted} style={[styles.input, !!error && { borderColor: colors.danger }]} {...props} />
      {!!error && <Text style={{ color: colors.danger, fontSize: 12 }}>{error}</Text>}
    </View>
  );
}

export function Badge({ label, color, bg }: { label: string; color: string; bg: string }) {
  return (
    <View style={[styles.badge, { backgroundColor: bg }]}>
      <Text style={[styles.badgeText, { color }]}>{label}</Text>
    </View>
  );
}

export function Loading({ label }: { label?: string }) {
  return (
    <View style={styles.center}>
      <ActivityIndicator size="large" color={colors.primary} />
      {!!label && <Text style={styles.muted}>{label}</Text>}
    </View>
  );
}

export function ErrorView({ message, onRetry }: { message: string; onRetry?: () => void }) {
  return (
    <View style={styles.center}>
      <Text style={[styles.muted, { textAlign: 'center' }]}>{message}</Text>
      {onRetry && <Button title="Thử lại" onPress={onRetry} variant="outline" small />}
    </View>
  );
}

export function EmptyState({ title, subtitle, action }: { title: string; subtitle?: string; action?: ReactNode }) {
  return (
    <View style={styles.center}>
      <Text style={styles.emptyTitle}>{title}</Text>
      {!!subtitle && <Text style={[styles.muted, { textAlign: 'center' }]}>{subtitle}</Text>}
      {action}
    </View>
  );
}

export function LoginRequired({ message }: { message: string }) {
  return (
    <EmptyState
      title="Bạn chưa đăng nhập"
      subtitle={message}
      action={<Button title="Đăng nhập" onPress={() => router.push('/login')} style={{ minWidth: 180 }} />}
    />
  );
}

export function Row({ label, value, bold }: { label: string; value?: ReactNode; bold?: boolean }) {
  return (
    <View style={styles.row}>
      <Text style={styles.muted}>{label}</Text>
      {typeof value === 'string' || typeof value === 'number' ? (
        <Text style={[styles.rowValue, bold && { fontWeight: '700', color: colors.primaryDark, fontSize: 16 }]}>{value}</Text>
      ) : (
        value
      )}
    </View>
  );
}

/**
 * Mép an toàn cho màn hình trong tab có nội dung cố định ở đáy (giỏ hàng, chat, lưới bánh).
 * iOS: thanh tab nổi đè lên nội dung -> chừa cả mép dưới (inset dưới trong tab = chiều cao thanh tab).
 * Android: native tabs đã tự chừa mép dưới -> chỉ cần mép trên.
 */
export const TAB_SCREEN_EDGES = Platform.OS === 'ios' ? (['top', 'bottom'] as const) : (['top'] as const);

export const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.bg },
  content: { padding: spacing.lg, gap: spacing.md, paddingBottom: 40 },
  btn: {
    minHeight: 48,
    borderRadius: radius.pill,
    paddingHorizontal: spacing.xl,
    alignItems: 'center',
    justifyContent: 'center',
  },
  btnSmall: { minHeight: 38, paddingHorizontal: spacing.lg },
  btnText: { fontSize: 15, fontWeight: '700' },
  card: {
    backgroundColor: colors.card,
    borderRadius: radius.lg,
    padding: spacing.lg,
    gap: spacing.sm,
    borderWidth: StyleSheet.hairlineWidth,
    borderColor: colors.border,
  },
  label: { fontSize: 13, fontWeight: '600', color: colors.text },
  input: {
    minHeight: 48,
    borderWidth: 1,
    borderColor: colors.border,
    borderRadius: radius.md,
    paddingHorizontal: spacing.md,
    fontSize: 15,
    color: colors.text,
    backgroundColor: '#fff',
  },
  badge: { alignSelf: 'flex-start', borderRadius: radius.pill, paddingHorizontal: 10, paddingVertical: 4 },
  badgeText: { fontSize: 12, fontWeight: '700' },
  center: { flex: 1, alignItems: 'center', justifyContent: 'center', padding: spacing.xl, gap: spacing.md },
  muted: { color: colors.textMuted, fontSize: 14 },
  emptyTitle: { fontSize: 18, fontWeight: '700', color: colors.text },
  title: { fontSize: 20, fontWeight: '800', color: colors.text },
  sectionTitle: { fontSize: 16, fontWeight: '700', color: colors.text },
  row: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', gap: spacing.md },
  rowValue: { color: colors.text, fontSize: 14, fontWeight: '600', flexShrink: 1, textAlign: 'right' },
});
