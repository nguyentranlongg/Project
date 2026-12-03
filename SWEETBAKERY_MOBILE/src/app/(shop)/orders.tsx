import { router, useFocusEffect } from 'expo-router';
import { useCallback, useState } from 'react';
import { FlatList, RefreshControl, Text } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { orderApi, type Order } from '@/api';
import { OrderCard } from '@/components/order-card';
import { Button, EmptyState, ErrorView, Loading, LoginRequired, styles } from '@/components/ui';
import { colors, spacing } from '@/constants/theme';
import { useAuth } from '@/context/auth';

export default function OrdersScreen() {
  const { user } = useAuth();
  const [orders, setOrders] = useState<Order[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [refreshing, setRefreshing] = useState(false);

  const load = useCallback(async () => {
    if (!user) return;
    setError(null);
    try {
      const list = await orderApi.list();
      const sorted = [...(list ?? [])].sort((a, b) => String(b.ngayDatHang ?? '').localeCompare(String(a.ngayDatHang ?? '')));
      setOrders(sorted);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setRefreshing(false);
    }
  }, [user]);

  // Tải lại mỗi khi quay lại tab (ví dụ sau khi đặt hàng / huỷ đơn)
  useFocusEffect(
    useCallback(() => {
      load();
    }, [load]),
  );

  return (
    <SafeAreaView style={styles.screen} edges={['top']}>
      <Text style={[styles.title, { paddingHorizontal: spacing.lg, paddingTop: spacing.sm }]}>Đơn hàng của tôi</Text>
      {!user ? (
        <LoginRequired message="Đăng nhập để xem lịch sử đơn hàng." />
      ) : error && !orders ? (
        <ErrorView message={error} onRetry={load} />
      ) : !orders ? (
        <Loading />
      ) : (
        <FlatList
          data={orders}
          keyExtractor={(o) => o.id}
          contentContainerStyle={{ padding: spacing.lg, gap: spacing.md, flexGrow: 1 }}
          refreshControl={<RefreshControl refreshing={refreshing} onRefresh={() => { setRefreshing(true); load(); }} tintColor={colors.primary} />}
          ListEmptyComponent={
            <EmptyState title="Chưa có đơn hàng" subtitle="Đơn bạn đặt sẽ hiển thị ở đây." action={<Button title="Đặt bánh ngay" onPress={() => router.navigate('/')} />} />
          }
          renderItem={({ item }) => <OrderCard order={item} onPress={() => router.push({ pathname: '/order/[id]', params: { id: item.id } })} />}
        />
      )}
    </SafeAreaView>
  );
}
