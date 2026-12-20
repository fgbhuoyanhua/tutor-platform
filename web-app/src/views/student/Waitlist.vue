<template>
  <div>
    <el-card>
      <template #header>
        <div class="head">
          <span>我的候补队列</span>
          <el-button type="primary" size="small" @click="$router.push('/tutors')">去找家教</el-button>
        </div>
        <div class="tip">
          候补规则：老师主页会直接列出未来 30 天内已被约满的时段，点击选择即可加入候补，系统自动排队并显示你的位置；
          老师拒绝 / 学生取消 / 超时关闭释放时段后，按排队顺序通知队首，收到通知后请在 30 分钟内下单，逾期自动过期并顺延下一位。
        </div>
      </template>
      <el-table :data="list" v-loading="loading" stripe>
        <el-table-column prop="tutorName" label="老师" width="120" />
        <el-table-column prop="subjectName" label="科目" width="110" />
        <el-table-column prop="appointDate" label="候补日期" width="130" />
        <el-table-column prop="timeSlot" label="时间段" width="140" />
        <el-table-column label="排队位置" width="130">
          <template #default="{ row }">
            <template v-if="row.status === 0 || row.status === 1">
              <el-tag size="small" type="warning" effect="plain">
                第 {{ row.queuePosition ?? '—' }} 位
              </el-tag>
            </template>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag size="small" :type="statusTag(row.status)">{{ row.statusLabel }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="加入时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="通知 / 截止时间" width="230">
          <template #default="{ row }">
            <div v-if="row.notifiedAt">通知：{{ formatDateTime(row.notifiedAt) }}</div>
            <div v-if="row.expireTime" :class="{ overdue: row.status === 1 }">
              截止：{{ formatDateTime(row.expireTime) }}
            </div>
            <span v-if="!row.notifiedAt && !row.expireTime">—</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.status === 1"
              link
              type="primary"
              size="small"
              @click="goOrder(row)"
            >
              去下单
            </el-button>
            <el-button
              v-if="row.status === 0 || row.status === 1"
              link
              type="danger"
              size="small"
              @click="cancel(row)"
            >
              取消候补
            </el-button>
            <span v-if="row.status > 1">—</span>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && list.length === 0" description="还没有候补记录，去家教列表看看心仪的老师吧" />
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage, ElMessageBox } from 'element-plus';
import { myWaitlist, cancelWaitlist, formatDateTime, type WaitlistVO } from '@tutor-platform/frontend-common';

const router = useRouter();
const loading = ref(false);
const list = ref<WaitlistVO[]>([]);

/** 带老师与释放时段跳到找家教页，直接定位预约弹窗 */
function goOrder(row: WaitlistVO) {
  router.push({
    path: '/tutors',
    query: {
      tutorId: String(row.tutorId || ''),
      date: row.appointDate || '',
      slot: row.timeSlot || '',
    },
  });
}

function statusTag(status: number): 'info' | 'warning' | 'success' | 'danger' {
  if (status === 0) return 'info';
  if (status === 1) return 'warning';
  if (status === 2) return 'success';
  return 'danger';
}

onMounted(() => load());

async function load() {
  loading.value = true;
  try {
    list.value = await myWaitlist();
  } catch (e) {
    ElMessage.error((e as Error).message);
  } finally {
    loading.value = false;
  }
}

async function cancel(row: WaitlistVO) {
  try {
    await ElMessageBox.confirm('确认取消这条候补？取消后排队位置将让给下一位同学。', '取消候补', {
      type: 'warning',
    });
    await cancelWaitlist(row.id);
    ElMessage.success('已取消候补');
    await load();
  } catch (e) {
    if (e === 'cancel' || (e as Error)?.name === 'CanceledError') return;
    ElMessage.error((e as Error).message);
  }
}
</script>

<style scoped>
.head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-weight: 600;
}
.tip {
  margin-top: 8px;
  font-size: 12px;
  color: #909399;
  font-weight: 400;
  line-height: 1.6;
}
.overdue {
  color: #e6a23c;
  font-weight: 600;
}
.muted { color: #c0c4cc; font-size: 12px; }
</style>