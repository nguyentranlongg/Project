import { Image } from 'expo-image';
import { router } from 'expo-router';
import { useCallback, useEffect, useMemo, useState } from 'react';
import { FlatList, Pressable, RefreshControl, ScrollView, Text, TextInput, View, useWindowDimensions } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { categoryApi, pastryApi, type Category, type Pastry } from '@/api';
import { ErrorView, Loading, styles, TAB_SCREEN_EDGES } from '@/components/ui';
import { colors, radius, spacing } from '@/constants/theme';
import { useCart } from '@/context/cart';
import { money } from '@/lib/format';

export default function MenuScreen() {
  const { width } = useWindowDimensions();
  const columns = width >= 700 ? 3 : 2;
  const cardWidth = (width - spacing.lg * 2 - spacing.md * (columns - 1)) / columns;

  const { add, count } = useCart();
  const [pastries, setPastries] = useState<Pastry[]>([]);
  const [categories, setCategories] = useState<Category[]>([]);
  const [category, setCategory] = useState<string | null>(null);
  const [keyword, setKeyword] = useState('');
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [reloadKey, setReloadKey] = useState(0);
  const load = useCallback(() => setReloadKey((k) => k + 1), []);

  useEffect(() => {
    let alive = true;
    Promise.all([pastryApi.list(), categoryApi.list()])
      .then(([ps, cs]) => {
        if (!alive) return;
        setPastries((ps ?? []).filter((p) => !p.status || p.status === 'ACTIVE'));
        setCategories((cs ?? []).filter((c) => c.active !== false));
        setError(null);
      })
      .catch((e: Error) => alive && setError(e.message))
      .finally(() => {
        if (!alive) return;
        setLoading(false);
        setRefreshing(false);
      });
    return () => {
      alive = false;
    };
  }, [reloadKey]);

  const shown = useMemo(() => {
    const k = keyword.trim().toLowerCase();
    return pastries.filter(
      (p) =>
        (!category || p.categoryId === category) &&
        (!k || p.name.toLowerCase().includes(k) || (p.description ?? '').toLowerCase().includes(k)),
    );
  }, [pastries, category, keyword]);

  if (loading) return <Loading label="Đang tải thực đơn..." />;
  if (error && !pastries.length) return <ErrorView message={error} onRetry={load} />;

  return (
    <SafeAreaView style={styles.screen} edges={TAB_SCREEN_EDGES}>
      <View style={{ paddingHorizontal: spacing.lg, paddingTop: spacing.sm, gap: spacing.md }}>
        <View style={styles.row}>
          <View>
            <Text style={{ color: colors.textMuted }}>Chào mừng tới</Text>
            <Text style={[styles.title, { color: colors.primaryDark }]}>Sweet Bakery 🧁</Text>
          </View>
          {count > 0 && (
            <Pressable onPress={() => router.navigate('/cart')} style={{ backgroundColor: colors.primary, borderRadius: radius.pill, paddingHorizontal: 14, paddingVertical: 8 }}>
              <Text style={{ color: '#fff', fontWeight: '700' }}>Giỏ: {count}</Text>
            </Pressable>
          )}
        </View>
        <TextInput
          value={keyword}
          onChangeText={setKeyword}
          placeholder="Tìm bánh, ví dụ: tiramisu, bánh mì..."
          placeholderTextColor={colors.textMuted}
          style={styles.input}
          returnKeyType="search"
          clearButtonMode="while-editing"
        />
      </View>

      <ScrollView horizontal showsHorizontalScrollIndicator={false} contentInsetAdjustmentBehavior="never" style={{ flexGrow: 0, flexShrink: 0 }} contentContainerStyle={{ paddingHorizontal: spacing.lg, paddingVertical: spacing.md, gap: spacing.sm }}>
        {[{ id: null as string | null, name: 'Tất cả' }, ...categories].map((c) => {
          const active = category === c.id;
          return (
            <Pressable
              key={c.id ?? 'all'}
              onPress={() => setCategory(c.id)}
              style={{
                paddingHorizontal: 14,
                paddingVertical: 8,
                borderRadius: radius.pill,
                backgroundColor: active ? colors.primary : colors.card,
                borderWidth: 1,
                borderColor: active ? colors.primary : colors.border,
              }}>
              <Text style={{ color: active ? '#fff' : colors.text, fontWeight: '600' }}>{c.name}</Text>
            </Pressable>
          );
        })}
      </ScrollView>

      <FlatList
        key={columns}
        style={{ flex: 1 }}
        data={shown}
        numColumns={columns}
        keyExtractor={(p) => p.id}
        columnWrapperStyle={{ gap: spacing.md }}
        contentContainerStyle={{ paddingHorizontal: spacing.lg, paddingBottom: 32, gap: spacing.md }}
        refreshControl={<RefreshControl refreshing={refreshing} onRefresh={() => { setRefreshing(true); load(); }} tintColor={colors.primary} />}
        ListEmptyComponent={<Text style={[styles.muted, { textAlign: 'center', marginTop: 40 }]}>Không tìm thấy bánh phù hợp.</Text>}
        renderItem={({ item }) => (
          <Pressable
            onPress={() => router.push({ pathname: '/product/[id]', params: { id: item.id } })}
            style={({ pressed }) => [{ width: cardWidth, backgroundColor: colors.card, borderRadius: radius.lg, overflow: 'hidden', borderWidth: 1, borderColor: colors.border }, pressed && { opacity: 0.9 }]}>
            <Image source={item.imageUrl ? { uri: item.imageUrl } : undefined} style={{ width: '100%', aspectRatio: 1, backgroundColor: colors.primarySoft }} contentFit="cover" transition={150} />
            <View style={{ padding: spacing.sm, gap: 4 }}>
              <Text numberOfLines={2} style={{ fontWeight: '600', color: colors.text, minHeight: 38 }}>
                {item.name}
              </Text>
              <View style={styles.row}>
                <Text style={{ color: colors.primaryDark, fontWeight: '800' }}>{money(item.price)}</Text>
                <Pressable
                  hitSlop={8}
                  onPress={() => add(item)}
                  accessibilityLabel={`Thêm ${item.name} vào giỏ`}
                  style={{ backgroundColor: colors.primary, width: 32, height: 32, borderRadius: 16, alignItems: 'center', justifyContent: 'center' }}>
                  <Text style={{ color: '#fff', fontSize: 20, fontWeight: '700', marginTop: -2 }}>+</Text>
                </Pressable>
              </View>
            </View>
          </Pressable>
        )}
      />
    </SafeAreaView>
  );
}
