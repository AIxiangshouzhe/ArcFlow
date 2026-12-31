package com.shishifanyi.classroom.data.db

object PreloadedEeEvGlossary {

    data class SeedTerm(
        val english: String,
        val chinese: String,
        val keepEnglish: Boolean = true,
        val boostInAsr: Boolean = true,
        val notes: String = ""
    )

    data class SeedCourse(
        val name: String,
        val domain: String,
        val description: String,
        val isGeneral: Boolean = false,
        val terms: List<SeedTerm>
    )

    val courses: List<SeedCourse> = listOf(
        SeedCourse(
            name = "EE & EV 综合通用",
            domain = "Electrical Engineering & EV",
            description = "电路基础、电磁、信号控制与电动汽车跨课程核心术语",
            isGeneral = true,
            terms = listOf(
                SeedTerm("Kirchhoff's voltage law", "基尔霍夫电压定律", true, true, "KVL，回路电压代数和为零"),
                SeedTerm("Kirchhoff's current law", "基尔霍夫电流定律", true, true, "KCL，节点电流代数和为零"),
                SeedTerm("Thevenin equivalent", "戴维南等效电路", true, true, "等效电压源与阻抗串联"),
                SeedTerm("Norton equivalent", "诺顿等效电路", true, true, "等效电流源与导纳并联"),
                SeedTerm("impedance", "阻抗", false, true, "Z = R + jX"),
                SeedTerm("admittance", "导纳", false, true, "Y = 1 / Z"),
                SeedTerm("reactance", "电抗", false, true, "容抗与感抗统称"),
                SeedTerm("phasor", "相量", false, true, "正弦稳态分析复数表示"),
                SeedTerm("three-phase", "三相", false, true, "三相交流系统"),
                SeedTerm("power factor", "功率因数", false, true, "有功功率与视在功率之比"),
                SeedTerm("reactive power", "无功功率", false, true, "单位 Var"),
                SeedTerm("apparent power", "视在功率", false, true, "单位 VA"),
                SeedTerm("harmonics", "谐波", false, true, "基波整数倍频率分量"),
                SeedTerm("EMI", "电磁干扰", true, true, "Electromagnetic Interference"),
                SeedTerm("EMC", "电磁兼容", true, true, "Electromagnetic Compatibility"),
                SeedTerm("oscilloscope", "示波器", false, false, "常用测量仪器"),
                SeedTerm("bandwidth", "带宽", false, false, "-3dB 频率范围"),
                SeedTerm("resonance", "谐振", false, true, "感抗与容抗相互抵消"),
                SeedTerm("inductance", "电感", false, false, "单位 H"),
                SeedTerm("capacitance", "电容", false, false, "单位 F"),
                SeedTerm("dielectric", "介电质", false, true, "绝缘介质材料"),
                SeedTerm("breakdown voltage", "击穿电压", false, true, "器件耐压极限"),
                SeedTerm("leakage current", "漏电流", false, true, "绝缘或反偏下的微小电流"),
                SeedTerm("grounding", "接地", false, false, "电气安全与参考电位")
            )
        ),
        SeedCourse(
            name = "电力电子与电机驱动",
            domain = "Power Electronics & Motor Drives",
            description = "功率半导体、逆变器拓扑、永磁同步电机与矢量控制",
            terms = listOf(
                SeedTerm("SiC MOSFET", "碳化硅场效应管", true, true, "宽禁带高压低损耗开关器件"),
                SeedTerm("IGBT", "绝缘栅双极型晶体管", true, true, "常用 EV 主驱功率器件"),
                SeedTerm("GaN", "氮化镓", true, true, "高频宽禁带功率半导体"),
                SeedTerm("MOSFET", "金属氧化物半导体场效应管", true, true, "压控型功率开关器件"),
                SeedTerm("PMSM", "永磁同步电机", true, true, "Permanent Magnet Synchronous Motor"),
                SeedTerm("IPMSM", "内置式永磁同步电机", true, true, "Interior PMSM，含磁阻转矩"),
                SeedTerm("BLDC", "无刷直流电机", true, true, "Brushless DC Motor"),
                SeedTerm("induction motor", "感应电机", true, true, "异步电机"),
                SeedTerm("FOC", "磁场定向控制", true, true, "Field-Oriented Control，矢量控制"),
                SeedTerm("DTC", "直接转矩控制", true, true, "Direct Torque Control"),
                SeedTerm("SVPWM", "空间矢量脉宽调制", true, true, "Space Vector PWM"),
                SeedTerm("SPWM", "正弦脉宽调制", true, true, "Sinusoidal PWM"),
                SeedTerm("PWM", "脉宽调制", true, true, "Pulse Width Modulation"),
                SeedTerm("d-q axis", "d-q 轴", true, true, "同步旋转坐标系"),
                SeedTerm("Park transformation", "派克变换", true, true, "静止 α-β 到旋转 d-q 变换"),
                SeedTerm("Clarke transformation", "克拉克变换", true, true, "三相 abc 到静止 α-β 变换"),
                SeedTerm("back-EMF", "反电动势", true, true, "电机旋转感应电压"),
                SeedTerm("flux weakening", "弱磁控制", true, true, "高速扩速运行控制"),
                SeedTerm("torque ripple", "转矩脉动", false, true, "转矩周期性波动"),
                SeedTerm("salient pole", "凸极", false, true, "Ld 与 Lq 不相等"),
                SeedTerm("reluctance torque", "磁阻转矩", false, true, "IPMSM 高速增扭来源"),
                SeedTerm("inverter", "逆变器", false, true, "DC 转 AC 变换器"),
                SeedTerm("rectifier", "整流器", false, true, "AC 转 DC 变换器"),
                SeedTerm("DC-DC converter", "直流变换器", true, true, "升压/降压/隔离变换"),
                SeedTerm("buck-boost", "升降压拓扑", true, true, "可升压也可降压的 DC-DC"),
                SeedTerm("dead time", "死区时间", false, true, "防止桥臂上下管直通"),
                SeedTerm("shoot-through", "桥臂直通", false, true, "上下开关管同时导通短路"),
                SeedTerm("gate driver", "栅极驱动器", true, true, "驱动功率管开关的隔离电路"),
                SeedTerm("switching loss", "开关损耗", false, true, "开通与关断瞬态损耗"),
                SeedTerm("conduction loss", "导通损耗", false, true, "通态压降与电阻损耗"),
                SeedTerm("soft switching", "软开关", false, true, "零电压/零电流开关"),
                SeedTerm("ZVS", "零电压开关", true, true, "Zero Voltage Switching"),
                SeedTerm("ZCS", "零电流开关", true, true, "Zero Current Switching"),
                SeedTerm("THD", "总谐波畸变率", true, true, "Total Harmonic Distortion"),
                SeedTerm("flyback", "反激拓扑", true, true, "隔离式小功率开关电源"),
                SeedTerm("dual active bridge", "双有源桥", true, true, "DAB，双向隔离 DC-DC"),
                SeedTerm("resolver", "旋变传感器", true, true, "电机转子位置检测")
            )
        ),
        SeedCourse(
            name = "动力电池与 BMS",
            domain = "Battery Systems & BMS",
            description = "电化学储能、锂电池建模、状态估算与热失控防护",
            terms = listOf(
                SeedTerm("BMS", "电池管理系统", true, true, "Battery Management System"),
                SeedTerm("SOC", "荷电状态", true, true, "State of Charge"),
                SeedTerm("SOH", "健康状态", true, true, "State of Health"),
                SeedTerm("SOP", "功率状态", true, true, "State of Power"),
                SeedTerm("SOE", "能量状态", true, true, "State of Energy"),
                SeedTerm("OCV", "开路电压", true, true, "Open Circuit Voltage"),
                SeedTerm("LFP", "磷酸铁锂", true, true, "LiFePO4 正极体系"),
                SeedTerm("NMC", "三元锂（镍钴锰）", true, true, "LiNiMnCoO2 正极体系"),
                SeedTerm("NCA", "镍钴铝", true, true, "高能量密度三元正极"),
                SeedTerm("solid-state battery", "固态电池", false, true, "采用固态电解质的电池"),
                SeedTerm("thermal runaway", "热失控", false, true, "电池链式放热失效"),
                SeedTerm("cell balancing", "电芯均衡", false, true, "消除串联单体不一致"),
                SeedTerm("passive balancing", "被动均衡", false, true, "电阻耗散式均衡"),
                SeedTerm("active balancing", "主动均衡", false, true, "电感/电容能量转移均衡"),
                SeedTerm("C-rate", "充放电倍率", true, true, "1C 表示 1 小时放完额定容量"),
                SeedTerm("lithium dendrite", "锂枝晶", false, true, "析锂刺穿隔膜风险"),
                SeedTerm("SEI", "固态电解质界面膜", true, true, "Solid Electrolyte Interphase"),
                SeedTerm("Kalman filter", "卡尔曼滤波", true, true, "经典状态估计算法"),
                SeedTerm("EKF", "扩展卡尔曼滤波", true, true, "Extended Kalman Filter，常用于 SOC"),
                SeedTerm("UKF", "无迹卡尔曼滤波", true, true, "Unscented Kalman Filter"),
                SeedTerm("coulomb counting", "安时积分法", false, true, "电流对时间积分估算 SOC"),
                SeedTerm("EIS", "电化学阻抗谱", true, true, "Electrochemical Impedance Spectroscopy"),
                SeedTerm("cathode", "正极", false, true, "放电时发生还原反应"),
                SeedTerm("anode", "负极", false, true, "放电时发生氧化反应"),
                SeedTerm("separator", "隔膜", false, true, "隔绝电子导通锂离子"),
                SeedTerm("electrolyte", "电解液", false, true, "锂离子传输介质"),
                SeedTerm("capacity fade", "容量衰减", false, true, "循环与日历老化损失"),
                SeedTerm("internal resistance", "内阻", false, true, "欧姆内阻与极化内阻"),
                SeedTerm("cell-to-pack", "CTP 无模组集成", true, true, "Cell-to-Pack"),
                SeedTerm("contactor", "高压接触器", false, true, "主正主负继电器开关"),
                SeedTerm("pre-charge", "预充电", true, true, "防止母线电容浪涌电流")
            )
        ),
        SeedCourse(
            name = "电动汽车整车与控制",
            domain = "EV Architecture & Control Theory",
            description = "三电架构、整车通信、快充标准、功能安全与经典/现代控制",
            terms = listOf(
                SeedTerm("VCU", "整车控制器", true, true, "Vehicle Control Unit"),
                SeedTerm("MCU", "电机控制器", true, true, "Motor Control Unit"),
                SeedTerm("OBC", "车载充电机", true, true, "On-Board Charger"),
                SeedTerm("PDU", "高压配电盒", true, true, "Power Distribution Unit"),
                SeedTerm("regenerative braking", "再生制动（动能回收）", false, true, "制动时电机发电回充电池"),
                SeedTerm("800V architecture", "800V 高压架构", true, true, "降低电流与线束损耗，支持超充"),
                SeedTerm("CAN bus", "CAN 总线", true, true, "Controller Area Network"),
                SeedTerm("CAN FD", "可变速率 CAN", true, true, "CAN with Flexible Data-Rate"),
                SeedTerm("LIN bus", "LIN 总线", true, true, "低成本车身子总线"),
                SeedTerm("AUTOSAR", "汽车开放系统架构", true, true, "Automotive Open System Architecture"),
                SeedTerm("ISO 26262", "ISO 26262 功能安全标准", true, true, "道路车辆功能安全"),
                SeedTerm("ASIL-D", "ASIL-D 最高安全等级", true, true, "Automotive Safety Integrity Level D"),
                SeedTerm("thermal management", "热管理系统", false, true, "电池/电机/座舱耦合热控"),
                SeedTerm("heat pump", "热泵系统", false, true, "提升低温制热能效"),
                SeedTerm("V2G", "车网互动", true, true, "Vehicle-to-Grid"),
                SeedTerm("V2L", "对外放电", true, true, "Vehicle-to-Load"),
                SeedTerm("DCFC", "直流快充", true, true, "DC Fast Charging"),
                SeedTerm("CCS", "联合充电系统", true, true, "Combined Charging System"),
                SeedTerm("NACS", "北美充电标准", true, true, "North American Charging Standard"),
                SeedTerm("drivetrain", "动力总成", false, true, "电机、减速器与传动系统"),
                SeedTerm("gear ratio", "传动比", false, true, "减速器速比"),
                SeedTerm("differential", "差速器", false, true, "分配左右车轮转速"),
                SeedTerm("PID controller", "PID 控制器", true, true, "比例-积分-微分控制"),
                SeedTerm("Bode plot", "波特图", true, true, "幅频与相频特性曲线"),
                SeedTerm("Nyquist plot", "奈奎斯特图", true, true, "极坐标频域稳定判据"),
                SeedTerm("phase margin", "相位裕度", false, true, "闭环稳定性指标"),
                SeedTerm("gain margin", "增益裕度", false, true, "闭环幅值稳定性指标"),
                SeedTerm("transfer function", "传递函数", false, true, "输出与输入的拉氏变换之比"),
                SeedTerm("Laplace transform", "拉普拉斯变换", true, true, "时域到复频域 s 变换"),
                SeedTerm("state-space", "状态空间", false, true, "现代控制理论建模方法"),
                SeedTerm("MPC", "模型预测控制", true, true, "Model Predictive Control"),
                SeedTerm("PLL", "锁相环", true, true, "Phase-Locked Loop，电网同步")
            )
        )
    )

    suspend fun seedIfEmpty(database: AppDatabase) {
        val courseDao = database.courseDao()
        val termDao = database.termDao()
        if (courseDao.count() > 0) return

        for (seedCourse in courses) {
            val courseId = courseDao.insert(
                CourseEntity(
                    name = seedCourse.name,
                    domain = seedCourse.domain,
                    description = seedCourse.description,
                    isGeneral = seedCourse.isGeneral
                )
            )
            termDao.insertAll(
                seedCourse.terms.map { term ->
                    TermEntity(
                        courseId = courseId,
                        englishTerm = term.english,
                        chineseTranslation = term.chinese,
                        keepEnglish = term.keepEnglish,
                        boostInAsr = term.boostInAsr,
                        notes = term.notes
                    )
                }
            )
        }
    }
}
