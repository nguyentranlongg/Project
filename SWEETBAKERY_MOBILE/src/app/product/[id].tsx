import { Image } from 'expo-image';
import { router, useLocalSearchParams } from 'expo-router';
import { useCallback, useEffect, useState } from 'react';
import { Pressable, ScrollView, Text, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { pastryApi, type Pastry } from '@/api';
import { Button, ErrorView, Loading, styles } from '@/components/ui';
import { colors, radius, spacing } from '@/constants/theme';
import { useCart } from '@/context/cart';
import { money } from '@/lib/format';

export default function ProductScreen() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const { add } = useCart();
  const [pastry, setPastry] = useState<Pastry | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [qty, setQty] = useState(1);
  const [added, setAdded] = useState(false);

  const [reloadKey, setReloadKey] = useState(0);
  const load = useCallback(() => setReloadKey((k) => k + 1), []);

  useEffect(() => {
    let alive = true;
    pastryApi
      .get(String(id))
      .then((p) => {
        if (!alive) return;
        setPastry(p);
        setError(null);
      })
      .catch((e: Error) => alive && setError(e.message));
    return () => {
      alive = false;
    };
  }, [id, reloadKey]);

  if (error) return <ErrorView message={error} onRetry={load} />;
  if (!pastry) return <Loading />;

  const soldOut = pastry.status && pastry.status !== 'ACTIVE';

  return (
    <SafeAreaView style={styles.screen} edges={['bottom']}>
      <ScrollView contentContainerStyle={{ paddingBottom: 24 }}>
        <Image source={pastry.imageUrl ? { uri: pastry.imageUrl } : undefined} style={{ width: '100%', aspectRatio: 1, backgroundColor: colors.primarySoft }} contentFit="cover" />
        <View style={{ padding: spacing.lg, gap: spacing.md }}>
          {!!pastry.categoryName && <Text style={{ color: colors.primary, fontWeight: '700' }}>{pastry.categoryName}</Text>}
          <Text style={styles.title}>{pastry.name}</Text>
          <Text style={{ fontSize: 22, fontWeight: '800', color: colors.primaryDark }}>{money(pastry.price)}</Text>
          {!!pastry.description && <Text style={{ color: colors.text, fontSize: 15, lineHeight: 22 }}>{pastry.description}</Text>}
          {soldOut && <Text style={{ color: colors.danger, fontWeight: '700' }}>Tạm hết hàng</Text>}
        </View>
      </ScrollView>

      <View style={{ flexDirection: 'row', gap: spacing.md, padding: spacing.lg, borderTopWidth: 1, borderColor: colors.border, backgroundColor: colors.card, alignItems: 'center' }}>
        <View style={{ flexDirection: 'row', alignItems: 'center', borderWidth: 1, borderColor: colors.border, borderRadius: radius.pill }}>
          <Pressable hitSlop={6} onPress={() => setQty((q) => Math.max(1, q - 1))} style={{ paddingHorizontal: 14, paddingVertical: 10 }}>
            <Text style={{ fontSize: 18, fontWeight: '700' }}>−</Text>
          </Pressable>
          <Text style={{ minWidth: 24, textAlign: 'center', fontWeight: '700' }}>{qty}</Text>
          <Pressable hitSlop={6} onPress={() => setQty((q) => Math.min(99, q + 1))} style={{ paddingHorizontal: 14, paddingVertical: 10 }}>
            <Text style={{ fontSize: 18, fontWeight: '700' }}>+</Text>
          </Pressable>
        </View>
        {added ? (
          <Button title="Xem giỏ hàng" variant="success" style={{ flex: 1 }} onPress={() => router.navigate('/cart')} />
        ) : (
          <Button
            title={`Thêm vào giỏ · ${money((pastry.price ?? 0) * qty)}`}
            disabled={!!soldOut}
            style={{ flex: 1 }}
            onPress={() => {
              add(pastry, qty);
              setAdded(true);
            }}
          />
        )}
      </View>
    </SafeAreaView>
  );
}
