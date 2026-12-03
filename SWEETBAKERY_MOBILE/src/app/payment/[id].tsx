import * as Clipboard from 'expo-clipboard';
import { Image } from 'expo-image';
import { router, useLocalSearchParams } from 'expo-router';
import { useCallback, useEffect, useState } from 'react';
import { Alert, Pressable, ScrollView, Text, View } from 'react-native';

import { orderApi, type QrPayment } from '@/api';
import { Button, Card, ErrorView, Loading, styles } from '@/components/ui';
import { colors, spacing } from '@/constants/theme';
import { money } from '@/lib/format';

export default function PaymentScreen() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const [qr, setQr] = useState<QrPayment | null>(null);
  const [error, setError] = useState<string | null>(null);

  const [reloadKey, setReloadKey] = useState(0);
  const load = useCallback(() => setReloadKey((k) => k + 1), []);

  useEffect(() => {
    let alive = true;
    orderApi
      .qr(String(id))
      .then((q) => {
        if (!alive) return;
        setQr(q);
        setError(null);
      })
      .catch((e: Error) => alive && setError(e.message));
    return () => {
      alive = false;
    };
  }, [id, reloadKey]);

  if (error) return <ErrorView message={error} onRetry={load} />;
  if (!qr) return <Loading label="Đang tạo mã QR..." />;

  const copy = async (label: string, value?: string | number) => {
    if (value == null) return;
    await Clipboard.setStringAsync(String(value));
    Alert.alert('Đã sao chép', `${label}: ${value}`);
  };

  return (
    <ScrollView contentInsetAdjustmentBehavior="automatic" style={styles.screen} contentContainerStyle={styles.content}>
      <Card style={{ alignItems: 'center' }}>
        <Text style={styles.sectionTitle}>Quét mã để thanh toán</Text>
        <Text style={[styles.muted, { textAlign: 'center' }]}>Mở app ngân hàng → Quét QR. Số tiền và nội dung đã được điền sẵn.</Text>
        <Image source={{ uri: qr.paymentUrl }} style={{ width: 280, height: 340 }} contentFit="contain" transition={200} />
      </Card>

      <Card>
        <CopyRow label="Số tiền" value={money(qr.amount)} onCopy={() => copy('Số tiền', qr.amount)} highlight />
        <CopyRow label="Ngân hàng" value={qr.bankId} />
        <CopyRow label="Số tài khoản" value={qr.accountNumber} onCopy={() => copy('Số tài khoản', qr.accountNumber)} />
        <CopyRow label="Chủ tài khoản" value={qr.accountName} />
        <CopyRow label="Nội dung" value={qr.addInfo} onCopy={() => copy('Nội dung', qr.addInfo)} />
      </Card>

      <Text style={[styles.muted, { textAlign: 'center' }]}>
        Sau khi cửa hàng xác nhận đã nhận tiền, đơn sẽ chuyển sang “Đã thanh toán” và bạn có thể xuất hoá đơn.
      </Text>
      <Button title="Tôi đã chuyển khoản – xem đơn hàng" onPress={() => router.replace({ pathname: '/order/[id]', params: { id: String(id) } })} />
    </ScrollView>
  );
}

function CopyRow({ label, value, onCopy, highlight }: { label: string; value?: string; onCopy?: () => void; highlight?: boolean }) {
  return (
    <View style={[styles.row, { paddingVertical: 4 }]}>
      <Text style={styles.muted}>{label}</Text>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: spacing.sm, flexShrink: 1 }}>
        <Text style={[styles.rowValue, highlight && { color: colors.primaryDark, fontSize: 17, fontWeight: '800' }]}>{value || '—'}</Text>
        {onCopy && (
          <Pressable onPress={onCopy} hitSlop={8}>
            <Text style={{ color: colors.primary, fontWeight: '700' }}>Chép</Text>
          </Pressable>
        )}
      </View>
    </View>
  );
}
