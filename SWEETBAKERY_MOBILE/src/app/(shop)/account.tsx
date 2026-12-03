import { useState } from 'react';
import { Alert, ScrollView, Text, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { authApi } from '@/api';
import { Button, Card, Field, LoginRequired, Row, styles } from '@/components/ui';
import { API_URL } from '@/config';
import { colors, spacing } from '@/constants/theme';
import { useAuth } from '@/context/auth';
import { fullName } from '@/lib/format';

export default function AccountScreen() {
  const { user, logout, refreshUser } = useAuth();

  if (!user) {
    return (
      <SafeAreaView style={styles.screen} edges={['top']}>
        <Text style={[styles.title, { paddingHorizontal: spacing.lg, paddingTop: spacing.sm }]}>Tài khoản</Text>
        <LoginRequired message="Đăng nhập để đặt hàng, xem đơn và xuất hoá đơn." />
        <Text style={[styles.muted, { textAlign: 'center', padding: spacing.lg, fontSize: 12 }]}>Máy chủ: {API_URL}</Text>
      </SafeAreaView>
    );
  }

  return (
    <SafeAreaView style={styles.screen} edges={['top']}>
      <ScrollView contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
        <Text style={styles.title}>Tài khoản</Text>
        <Card>
          <View style={{ flexDirection: 'row', alignItems: 'center', gap: spacing.md }}>
            <View style={{ width: 52, height: 52, borderRadius: 26, backgroundColor: colors.primarySoft, alignItems: 'center', justifyContent: 'center' }}>
              <Text style={{ fontSize: 22, fontWeight: '800', color: colors.primaryDark }}>{(fullName(user) || '?').slice(-1).toUpperCase()}</Text>
            </View>
            <View style={{ flex: 1 }}>
              <Text style={styles.sectionTitle}>{fullName(user)}</Text>
              <Text style={styles.muted}>Khách hàng</Text>
            </View>
          </View>
          <Row label="Tên đăng nhập" value={user.username || '—'} />
          <Row label="Email" value={user.email || '—'} />
          <Row label="Điện thoại" value={user.phoneNumber || '—'} />
        </Card>


        {/* key: tạo lại form khi đổi tài khoản / địa chỉ thay đổi từ nơi khác */}
        <AddressForm key={`${user.id}:${user.address ?? ''}`} initial={user.address ?? ''} onSaved={refreshUser} />

        <Button
          title="Đăng xuất"
          variant="outline"
          onPress={() =>
            Alert.alert('Đăng xuất?', '', [
              { text: 'Huỷ', style: 'cancel' },
              { text: 'Đăng xuất', style: 'destructive', onPress: () => logout() },
            ])
          }
        />
        <Text style={[styles.muted, { textAlign: 'center', fontSize: 12 }]}>Máy chủ: {API_URL}</Text>
      </ScrollView>
    </SafeAreaView>
  );
}

function AddressForm({ initial, onSaved }: { initial: string; onSaved: () => Promise<unknown> }) {
  const [address, setAddress] = useState(initial);
  const [saving, setSaving] = useState(false);

  const save = async () => {
    setSaving(true);
    try {
      await authApi.updateAddress(address.trim());
      Alert.alert('Đã lưu địa chỉ');
      await onSaved();
    } catch (e) {
      Alert.alert('Không lưu được', (e as Error).message);
    } finally {
      setSaving(false);
    }
  };

  return (
    <Card>
      <Text style={styles.sectionTitle}>Địa chỉ giao hàng</Text>
      <Field label="Địa chỉ" value={address} onChangeText={setAddress} multiline />
      <Button title="Lưu địa chỉ" variant="ghost" small onPress={save} loading={saving} disabled={address.trim() === initial} />
    </Card>
  );
}
