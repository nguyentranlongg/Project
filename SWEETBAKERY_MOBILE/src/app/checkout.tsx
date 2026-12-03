import { router } from 'expo-router';
import { useState } from 'react';
import { Alert, KeyboardAvoidingView, Platform, Pressable, ScrollView, Text, View } from 'react-native';

import { authApi, orderApi } from '@/api';
import { Button, Card, EmptyState, Field, LoginRequired, Row, styles } from '@/components/ui';
import { colors, radius, spacing } from '@/constants/theme';
import { useAuth } from '@/context/auth';
import { useCart } from '@/context/cart';
import { fullName, money } from '@/lib/format';
import { payWithVnpay, vnpayMessage } from '@/lib/vnpay';

type Method = 'CASH' | 'VIETQR' | 'VNPAY';
const METHODS: { key: Method; title: string; desc: string }[] = [
  { key: 'VNPAY', title: 'VNPay', desc: 'Thẻ ATM nội địa, Visa/Master, QR VNPay. Đơn được xác nhận ngay khi thanh toán xong.' },
  { key: 'VIETQR', title: 'Chuyển khoản VietQR', desc: 'Quét mã QR bằng app ngân hàng, cửa hàng xác nhận sau khi nhận tiền.' },
  { key: 'CASH', title: 'Tiền mặt khi nhận hàng', desc: 'Thanh toán trực tiếp khi nhận bánh.' },
];

export default function CheckoutScreen() {
  const { user, refreshUser } = useAuth();
  const { items, total, clear } = useCart();
  const [address, setAddress] = useState(user?.address ?? '');
  const [method, setMethod] = useState<Method>('VIETQR');
  const [submitting, setSubmitting] = useState(false);

  if (!user) return <LoginRequired message="Đăng nhập để đặt hàng." />;
  if (!items.length) return <EmptyState title="Giỏ hàng trống" action={<Button title="Về thực đơn" onPress={() => router.navigate('/')} />} />;

  const submit = async () => {
    const addr = address.trim();
    if (!addr) {
      Alert.alert('Thiếu địa chỉ', 'Vui lòng nhập địa chỉ giao hàng.');
      return;
    }
    setSubmitting(true);
    try {
      // Đơn hàng dùng địa chỉ trong hồ sơ -> cập nhật nếu khách đổi
      if (addr !== (user.address ?? '')) {
        await authApi.updateAddress(addr);
        await refreshUser();
      }
      const lines = items.map((i) => ({ pastryId: i.pastryId, qty: i.qty }));

      if (method === 'VNPAY') {
        // Đơn chỉ được tạo sau khi VNPay báo thành công -> giữ giỏ hàng nếu khách huỷ
        const result = await payWithVnpay(lines, addr);
        if (result.status === 'success') {
          clear();
          router.replace({ pathname: '/order/[id]', params: { id: result.orderId } });
        } else if (result.status === 'failed') {
          Alert.alert('Thanh toán chưa thành công', vnpayMessage(result.code));
        } else {
          Alert.alert('Đã đóng trang thanh toán', 'Đơn hàng chưa được tạo. Bạn có thể thanh toán lại bất cứ lúc nào.');
        }
        return;
      }

      const order = await orderApi.checkout(lines, method, addr);
      if (!order?.id) throw new Error('Không tạo được đơn hàng.');
      clear();
      if (method === 'VIETQR') router.replace({ pathname: '/payment/[id]', params: { id: order.id } });
      else router.replace({ pathname: '/order/[id]', params: { id: order.id } });
    } catch (e) {
      Alert.alert('Đặt hàng thất bại', (e as Error).message);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <KeyboardAvoidingView style={styles.screen} behavior={Platform.OS === 'ios' ? 'padding' : undefined} keyboardVerticalOffset={90}>
      <ScrollView contentInsetAdjustmentBehavior="automatic" contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
        <Card>
          <Text style={styles.sectionTitle}>Người nhận</Text>
          <Row label="Họ tên" value={fullName(user) || '—'} />
          <Row label="Số điện thoại" value={user.phoneNumber || '—'} />
          <Field label="Địa chỉ giao hàng" value={address} onChangeText={setAddress} placeholder="Số nhà, đường, phường, quận..." multiline />
        </Card>

        <Card>
          <Text style={styles.sectionTitle}>Phương thức thanh toán</Text>
          {METHODS.map((m) => {
            const active = method === m.key;
            return (
              <Pressable
                key={m.key}
                onPress={() => setMethod(m.key)}
                style={{ flexDirection: 'row', gap: spacing.md, padding: spacing.md, borderRadius: radius.md, borderWidth: 1.5, borderColor: active ? colors.primary : colors.border, backgroundColor: active ? colors.primarySoft : '#fff' }}>
                <View style={{ width: 20, height: 20, borderRadius: 10, borderWidth: 2, borderColor: colors.primary, alignItems: 'center', justifyContent: 'center', marginTop: 2 }}>
                  {active && <View style={{ width: 10, height: 10, borderRadius: 5, backgroundColor: colors.primary }} />}
                </View>
                <View style={{ flex: 1, gap: 2 }}>
                  <Text style={{ fontWeight: '700', color: colors.text }}>{m.title}</Text>
                  <Text style={styles.muted}>{m.desc}</Text>
                </View>
              </Pressable>
            );
          })}
        </Card>

        <Card>
          <Text style={styles.sectionTitle}>Đơn hàng ({items.reduce((s, i) => s + i.qty, 0)} sản phẩm)</Text>
          {items.map((i) => (
            <Row key={i.pastryId} label={`${i.qty} × ${i.name}`} value={money(i.price * i.qty)} />
          ))}
          <View style={{ height: 1, backgroundColor: colors.border, marginVertical: 4 }} />
          <Row label="Tổng cộng" value={money(total)} bold />
        </Card>

        <Button title={`Đặt hàng · ${money(total)}`} onPress={submit} loading={submitting} />
      </ScrollView>
    </KeyboardAvoidingView>
  );
}
