import { Image } from 'expo-image';
import { router, useFocusEffect, useLocalSearchParams } from 'expo-router';
import { useCallback, useState } from 'react';
import { Alert, RefreshControl, ScrollView, Text, View } from 'react-native';

import { orderApi, type Order } from '@/api';
import { Badge, Button, Card, ErrorView, Loading, Row, styles } from '@/components/ui';
import { colors, radius, spacing } from '@/constants/theme';
import { downloadAndShareInvoice } from '@/lib/invoice';
import { dateTime, isOrderPaid, money, needsQrConfirm, orderStatus, paymentMethodKey, paymentMethodLabel } from '@/lib/format';

export default function OrderDetailScreen() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const [order, setOrder] = useState<Order | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [refreshing, setRefreshing] = useState(false);
  const [exporting, setExporting] = useState(false);
  const [cancelling, setCancelling] = useState(false);

  const load = useCallback(async () => {
    setError(null);
    try {
      setOrder(await orderApi.get(String(id)));
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setRefreshing(false);
    }
  }, [id]);

  useFocusEffect(
    useCallback(() => {
      load();
    }, [load]),
  );

  if (error && !order) return <ErrorView message={error} onRetry={load} />;
  if (!order) return <Loading />;

  const st = orderStatus(order.trangThai);
  const status = String(order.trangThai ?? '').toUpperCase();
  const canCancel = status === 'PENDING' || status === 'PAID';
  const waitingTransfer = needsQrConfirm(order) && status === 'PENDING';

  const exportInvoice = async () => {
    setExporting(true);
    try {
      await downloadAndShareInvoice(order.id);
    } catch (e) {
      Alert.alert('Không xuất được hoá đơn', (e as Error).message);
    } finally {
      setExporting(false);
    }
  };

  const cancel = () => {
    const doCancel = async (reason: string) => {
      setCancelling(true);
      try {
        await orderApi.cancel(order.id, reason);
        await load();
      } catch (e) {
        Alert.alert('Không huỷ được đơn', (e as Error).message);
      } finally {
        setCancelling(false);
      }
    };
    Alert.alert(
      'Huỷ đơn hàng?',
      status === 'PAID' ? 'Đơn đã thanh toán sẽ chuyển sang chờ hoàn tiền.' : 'Bạn chắc chắn muốn huỷ đơn này?',
      [
        { text: 'Không', style: 'cancel' },
        { text: 'Đổi ý, không mua nữa', onPress: () => doCancel('Khách đổi ý') },
        { text: 'Đặt nhầm', style: 'destructive', onPress: () => doCancel('Khách đặt nhầm') },
      ],
    );
  };

  return (
    <ScrollView
      contentInsetAdjustmentBehavior="automatic"
      style={styles.screen}
      contentContainerStyle={styles.content}
      refreshControl={<RefreshControl refreshing={refreshing} onRefresh={() => { setRefreshing(true); load(); }} tintColor={colors.primary} />}>
      <Card>
        <View style={styles.row}>
          <Text style={styles.sectionTitle} selectable>
            #{order.id.slice(0, 8).toUpperCase()}
          </Text>
          <Badge {...st} />
        </View>
        <Row label="Ngày đặt" value={dateTime(order.ngayDatHang)} />
        <Row label="Thanh toán" value={paymentMethodLabel(order.paymentMethod)} />
        <Row
          label="Trạng thái thanh toán"
          value={isOrderPaid(order) ? 'Đã thanh toán' : paymentMethodKey(order.paymentMethod) === 'CASH' ? 'Trả khi nhận hàng' : 'Chưa thanh toán'}
        />
        {!!order.customerAddress && <Row label="Giao đến" value={order.customerAddress} />}
        {!!order.lyDoHuy && <Row label="Lý do huỷ" value={order.lyDoHuy} />}
      </Card>

      {waitingTransfer && (
        <Card style={{ backgroundColor: colors.warningSoft, borderColor: colors.warning }}>
          <Text style={{ color: colors.warning, fontWeight: '700' }}>Đang chờ cửa hàng xác nhận chuyển khoản</Text>
          <Text style={{ color: colors.text }}>Nếu bạn chưa chuyển, mở lại mã QR để thanh toán.</Text>
          <Button title="Mở mã QR thanh toán" variant="outline" small onPress={() => router.push({ pathname: '/payment/[id]', params: { id: order.id } })} />
        </Card>
      )}

      <Card>
        <Text style={styles.sectionTitle}>Sản phẩm</Text>
        {(order.items ?? []).map((it, idx) => (
          <View key={it.id ?? idx} style={{ flexDirection: 'row', gap: spacing.md, alignItems: 'center' }}>
            <Image source={it.image ? { uri: it.image } : undefined} style={{ width: 48, height: 48, borderRadius: radius.sm, backgroundColor: colors.primarySoft }} />
            <View style={{ flex: 1 }}>
              <Text style={{ color: colors.text, fontWeight: '600' }} numberOfLines={2}>
                {it.name}
              </Text>
              <Text style={styles.muted}>Số lượng: {it.qty}</Text>
            </View>
            <Text style={{ fontWeight: '700', color: colors.text }}>{money((it.price ?? 0) * it.qty)}</Text>
          </View>
        ))}
        <View style={{ height: 1, backgroundColor: colors.border, marginVertical: 4 }} />
        <Row label="Tổng cộng" value={money(order.tongTien)} bold />
      </Card>

      {isOrderPaid(order) && <Button title="Xuất hoá đơn (PDF)" onPress={exportInvoice} loading={exporting} />}
      {canCancel && <Button title="Huỷ đơn hàng" variant="outline" onPress={cancel} loading={cancelling} />}
    </ScrollView>
  );
}
