import { Pressable, Text, View } from 'react-native';

import type { Order } from '@/api';
import { Badge, styles } from '@/components/ui';
import { colors, spacing } from '@/constants/theme';
import { dateTime, money, orderStatus, paymentMethodLabel } from '@/lib/format';

export function OrderCard({ order, onPress }: { order: Order; onPress: () => void }) {
  const st = orderStatus(order.trangThai);
  const count = (order.items ?? []).reduce((s, i) => s + (i.qty || 0), 0);
  return (
    <Pressable onPress={onPress} style={({ pressed }) => [styles.card, pressed && { opacity: 0.85 }]}>
      <View style={[styles.row, { alignItems: 'flex-start' }]}>
        <View style={{ flex: 1, gap: 2 }}>
          <Text style={{ fontWeight: '700', color: colors.text }} numberOfLines={1}>
            #{order.id.length > 14 ? order.id.slice(0, 8).toUpperCase() : order.id.toUpperCase()}
          </Text>
          <Text style={styles.muted}>{dateTime(order.ngayDatHang)}</Text>
        </View>
        <Badge {...st} />
      </View>
      <View style={[styles.row, { marginTop: spacing.xs }]}>
        <Text style={styles.muted}>
          {count} sản phẩm · {paymentMethodLabel(order.paymentMethod)}
        </Text>
        <Text style={{ fontWeight: '800', color: colors.primaryDark }}>{money(order.tongTien)}</Text>
      </View>
    </Pressable>
  );
}
