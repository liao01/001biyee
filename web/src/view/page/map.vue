<template>
  <div class="map-container">
    <div id="mapDiv" class="full-map"></div>

    <div class="sidebar">
      <div class="map-sidebar__heading">
        <strong>目的地地图</strong>
        <span>探索旅行者分享过的地点</span>
      </div>
      <a-input-search
          v-model:value="searchQuery"
          placeholder="搜索景区 / 城市 / 地址"
          allow-clear
          enter-button
          @search="handleSearch"
          @clear="resetSearch"
          class="search-box"
      />
      <div class="location-list" v-if="filteredLocations.length > 0">
        <div
            v-for="item in filteredLocations"
            :key="item.id"
            class="list-item"
            :class="{ active: activeLocation?.id === item.id }"
            @click="focusLocation(item)"
        >
          <div class="item-info">
            <h4>{{ item.name }}</h4>
            <p>{{ item.formattedAddress || '查看详情' }}</p>
          </div>
          <right-outlined />
        </div>
      </div>
      <a-empty v-else :image="simpleImage" description="暂无景区数据" />
    </div>

    <transition name="slide-fade">
      <LocationCard
          v-if="activeLocation"
          :location="activeLocation"
          @close="handleClose"
          class="location-card-overlay"
      />
    </transition>
  </div>
</template>

<script setup>
import { ref, onBeforeUnmount, onMounted, computed, watch } from "vue";
import axios from "axios";
import { message, Empty } from "ant-design-vue";
import { RightOutlined } from '@ant-design/icons-vue';
import LocationCard from "../../components/card/locationCard.vue";
import { BASE_URL } from "../../utils/baseUrl";
import store from '../../store/index.js'
import { loadAmap } from '../../modules/itinerary-map/amapLoader.js'
import { createCommunityMarkerContent } from './communityMarkerContent.js'

const simpleImage = Empty.PRESENTED_IMAGE_SIMPLE;
let map = null;
let amap = null;
const markers = []; // 存储 marker 引用

const locations = ref([]);
const activeLocation = ref(null);
const searchQuery = ref("");
const previousView = ref(null);
const allLocations = ref([]); // 保存全部地点

// 过滤后的列表
const filteredLocations = computed(() => locations.value);

let disposed = false
let locationsFailed = false

// 底图不依赖地点数据：未登录时地点接口返回 401，地图仍应显示。
onMounted(() => {
  loadLocations();
  void initMap();
});

// 在本页登录后补取地点，无需刷新页面。
watch(() => store.state.member?.id, (id) => {
  if (id && locationsFailed) loadLocations();
});

onBeforeUnmount(() => {
  disposed = true
  markers.forEach(marker => marker.setMap?.(null))
  markers.splice(0, markers.length)
  map?.destroy?.()
  map = null
  amap = null
})

function loadLocations() {
  locationsFailed = false;
  axios.get(BASE_URL+"/lyw/web/location/findLocationAll")
    .then(res => {
      if (res.data.success) {
        locations.value = res.data.content || [];
        allLocations.value = res.data.content || [];
        renderMarkers();
      }
    })
    .catch(() => {
      locationsFailed = true;
      if (!disposed) message.error("获取数据失败");
    });
}

function handleSearch(value) {
  const keyword = value?.trim();
  if (!keyword) {
    resetSearch();
    return;
  }

  axios.get(BASE_URL+"/lyw/web/location/searchLocation", {
    params: { keyword }
  }).then(res => {
    if (res.data.success) {
      locations.value = res.data.content || [];
      activeLocation.value = null;
      previousView.value = null;

      // 重新渲染地图 Marker
      renderMarkers();

      if (locations.value.length === 0) {
        message.info("未搜索到相关景区");
      }
    }
  }).catch(() => {
    message.error("搜索失败");
  });
}

function resetSearch() {
  searchQuery.value = "";
  locations.value = allLocations.value;
  activeLocation.value = null;
  previousView.value = null;
  renderMarkers();
}

async function initMap() {
  try {
    const loaded = await loadAmap()
    if (disposed) return
    amap = loaded
    map = new amap.Map("mapDiv", {
      zoom: 5,
      center: [108.948024, 34.223159],
      viewMode: "3D",
      pitch: 45,
      mapStyle: "amap://styles/whitesmoke",
    });
    renderMarkers();
  } catch (error) {
    if (!disposed) message.error(error.message || "地图加载失败")
  }
}

function renderMarkers() {
  if (!map || !amap) return;
  // 清除旧的 markers
  markers.forEach(m => m.setMap(null));
  markers.splice(0, markers.length);

  locations.value.forEach(loc => {
    if (!loc.longitude || !loc.latitude) return;

    const markerContent = createCommunityMarkerContent(loc.name)

    const marker = new amap.Marker({
      position: [loc.longitude, loc.latitude],
      content: markerContent,
      offset: new amap.Pixel(-15, -15),
      extData: loc.id
    });

    marker.on("click", () => focusLocation(loc));
    marker.setMap(map);
    markers.push(marker);
  });
}

// 2. 修改聚焦函数
function focusLocation(loc) {
  if (!map) {
    activeLocation.value = loc;
    return;
  }
  // 如果当前没有激活的景区，说明是从全局视角跳转的，记录下当前位置
  if (!activeLocation.value) {
    previousView.value = {
      zoom: map.getZoom(),
      center: map.getCenter()
    };
  }

  activeLocation.value = loc;
  // 执行飞行效果
  map.setZoomAndCenter(15, [loc.longitude, loc.latitude], false, 1000);
}

// 3. 新增关闭弹窗的处理函数
function handleClose() {
  activeLocation.value = null;
  if (!map) return;

  // 如果有记录之前的视角，则跳回
  if (previousView.value) {
    map.setZoomAndCenter(
        previousView.value.zoom,
        [previousView.value.center.lng, previousView.value.center.lat],
        false,
        1000
    );
    // 重置记录，防止逻辑混乱
    previousView.value = null;
  } else {
    // 如果没有记录（异常情况），回到默认中心
    map.setZoomAndCenter(5, [108.948024, 34.223159], false, 1000);
  }
}
</script>

<style scoped>
/* 容器全屏化 */
.map-container {
  position: relative;
  width: 100%;
  height: calc(100dvh - var(--travel-header-height));
  overflow: hidden;
  background: var(--travel-color-bg-subtle);
}

.full-map {
  width: 100%;
  height: 100%;
}

.sidebar {
  position: absolute;
  left: 20px;
  top: 20px;
  bottom: 20px;
  width: 320px;
  z-index: 100;
  background: rgb(255 255 255 / 96%);
  border: 1px solid var(--travel-color-border);
  border-radius: var(--travel-radius-lg);
  box-shadow: var(--travel-shadow-float);
  display: flex;
  flex-direction: column;
  padding: 20px;
}
.map-sidebar__heading {
  display: grid;
  gap: 4px;
  margin-bottom: 18px;
}
.map-sidebar__heading strong { font-size: 19px; }
.map-sidebar__heading span { color: var(--travel-color-text-muted); font-size: 12px; }

.search-box {
  margin-bottom: 20px;
}

.location-list {
  flex: 1;
  overflow-y: auto;
}

/* 列表条目美化 */
.list-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px;
  border-radius: 12px;
  cursor: pointer;
  transition: background var(--travel-transition), color var(--travel-transition);
  margin-bottom: 8px;
  border: 1px solid transparent;
}

.list-item:hover {
  background: var(--travel-color-brand-soft);
  color: var(--travel-color-brand);
}

.list-item.active {
  background: var(--travel-color-brand);
  color: white;
}

.item-info h4 {
  margin: 0;
  font-size: 15px;
  color: inherit;
}
.item-info p {
  margin: 4px 0 0;
  font-size: 12px;
  opacity: 0.8;
}

/* 详情卡片悬浮 */
.location-card-overlay {
  position: absolute;
  right: 20px;
  bottom: 40px; /* 放在右下角，避免遮挡视觉中心 */
  width: 400px;
  z-index: 999;
  box-shadow: var(--travel-shadow-float);
  border-radius: 20px;
}

/* 自定义 Marker 样式 */
:deep(.custom-marker) {
  display: flex;
  flex-direction: column;
  align-items: center;
}

:deep(.marker-pin) {
  width: 24px;
  height: 24px;
  background: var(--travel-color-brand);
  border: 3px solid #fff;
  border-radius: 50% 50% 50% 0;
  transform: rotate(-45deg);
  box-shadow: 0 2px 5px rgba(0,0,0,0.3);
}

@media (max-width: 767px) {
  .sidebar {
    bottom: auto;
    left: 12px;
    max-height: 42%;
    right: 12px;
    top: 12px;
    width: auto;
  }
  .location-card-overlay {
    bottom: 14px;
    left: 12px;
    right: 12px;
    width: auto;
  }
}

:deep(.marker-label) {
  background: white;
  padding: 2px 8px;
  border-radius: 4px;
  font-size: 12px;
  margin-top: 5px;
  box-shadow: 0 2px 4px rgba(0,0,0,0.1);
  white-space: nowrap;
}

</style>
