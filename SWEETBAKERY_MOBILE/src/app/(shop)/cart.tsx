import { Image } from 'expo-image';
import { router } from 'expo-router';
import { FlatList, Pressable, Text, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { Button, EmptyState, styles, TAB_SCREEN_EDGES } from '@/components/ui';
import { colors, radius, spacing } from '@/constants/theme';
import { useAuth } from '@/context/auth';
import { useCart } from '@/context/cart';
import { money } from '@/lib/format';

export default function CartScreen() {
  const { items, total, setQty, remove } = useCart();
  const { user } = useAuth();

  return (
    <SafeAreaView style={styles.screen} edges={TAB_SCREEN_EDGES}>
      <Text style={[styles.title, { paddingHorizontal: spacing.lg, paddingTop: spacing.sm }]}>Giỏ hàng</Text>
      {items.length === 0 ? (
        <EmptyState
          title="Giỏ hàng trống"
          subtitle="Chọn vài chiếc bánh thật ngon nhé!"
          action={<Button title="Xem thực đơn" onPress={() => router.navigate('/')} />}
        />
      ) : (
        <>
          <FlatList
            data={items}
            keyExtractor={(i) => i.pastryId}
            contentContainerStyle={{ padding: spacing.lg, gap: spacing.md }}
            renderItem={({ item }) => (
              <View style={[styles.card, { flexDirection: 'row', alignItems: 'center', gap: spacing.md }]}>
                <Pressable onPress={() => router.push({ pathname: '/product/[id]', params: { id: item.pastryId } })}>
                  <Image source={item.imageUrl ? { uri: item.imageUrl } : undefined} style={{ width: 64, height: 64, borderRadius: radius.md, backgroundColor: colors.primarySoft }} />
                </Pressable>
                <View style={{ flex: 1, gap: 4 }}>
                  <Text numberOfLines={2} style={{ fontWeight: '600', color: colors.text }}>
                    {item.name}
                  </Text>
                  <Text style={{ color: colors.primaryDark, fontWeight: '700' }}>{money(item.price * item.qty)}</Text>
                  <View style={{ flexDirection: 'row', alignItems: 'center', gap: spacing.sm }}>
                    <QtyButton label="−" onPress={() => setQty(item.pastryId, item.qty - 1)} />
                    <Text style={{ minWidth: 22, textAlign: 'center', fontWeight: '700' }}>{item.qty}</Text>
                    <QtyButton label="+" onPress={() => setQty(item.pastryId, item.qty + 1)} />
                    <Pressable onPress={() => remove(item.pastryId)} hitSlop={8} style={{ marginLeft: 'auto' }}>
                      <Text style={{ color: colors.danger, fontWeight: '600' }}>Xoá</Text>
                    </Pressable>
                  </View>
                </View>
              </View>
            )}
          />
          <View style={{ padding: spacing.lg, gap: spacing.md, borderTopWidth: 1, borderColor: colors.border, backgroundColor: colors.card }}>
            <View style={styles.row}>
              <Text style={styles.muted}>Tạm tính</Text>
              <Text style={{ fontSize: 20, fontWeight: '800', color: colors.primaryDark }}>{money(total)}</Text>
            </View>
            <Button
              title={user ? 'Đặt hàng' : 'Đăng nhập để đặt hàng'}
              onPress={() => router.push(user ? '/checkout' : '/login')}
            />
          </View>
        </>
      )}
    </SafeAreaView>
  );
}

function QtyButton({ label, onPress }: { label: string; onPress: () => void }) {
  return (
    <Pressable
      onPress={onPress}
      hitSlop={6}
      style={{ width: 30, height: 30, borderRadius: 15, borderWidth: 1, borderColor: colors.border, alignItems: 'center', justifyContent: 'center' }}>
      <Text style={{ fontSize: 16, fontWeight: '700' }}>{label}</Text>
    </Pressable>
  );
}
