import { router, useLocalSearchParams } from 'expo-router';
import { Text, View } from 'react-native';

import { Button, styles } from '@/components/ui';
import { colors, spacing } from '@/constants/theme';
import { useCart } from '@/context/cart';
import { vnpayMessage } from '@/lib/vnpay';

/**
 * Deep link VNPay trả về: sweetbakerymobile://payment-result?status=...&orderId=...&code=...
 * Thường kết quả được nhận ngay trong màn hình Đặt hàng; màn hình này dùng khi app được mở lại bằng link.
 */
export default function PaymentResultScreen() {
  const { status, orderId, code } = useLocalSearchParams<{ status?: string; orderId?: string; code?: string }>();
  const { clear } = useCart();
  const ok = status === 'success' && !!orderId;

  return (
    <View style={[styles.screen, { alignItems: 'center', justifyContent: 'center', padding: spacing.xl, gap: spacing.lg }]}>
      <Text style={{ fontSize: 56 }}>{ok ? '✅' : '⚠️'}</Text>
      <Text style={[styles.title, { textAlign: 'center' }]}>{ok ? 'Thanh toán thành công' : 'Thanh toán chưa thành công'}</Text>
      <Text style={[styles.muted, { textAlign: 'center' }]}>
        {ok ? 'Cảm ơn bạn! Đơn hàng đã được ghi nhận và thanh toán.' : vnpayMessage(code)}
      </Text>
      {ok ? (
        <Button
          title="Xem đơn hàng"
          style={{ alignSelf: 'stretch' }}
          onPress={() => {
            clear();
            router.replace({ pathname: '/order/[id]', params: { id: String(orderId) } });
          }}
        />
      ) : (
        <Button title="Quay lại giỏ hàng" style={{ alignSelf: 'stretch' }} onPress={() => router.replace('/cart')} />
      )}
      <Text style={{ color: colors.textMuted, fontSize: 12 }}>{orderId ? `Mã giao dịch: ${orderId}` : ''}</Text>
    </View>
  );
}
